/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

// Сертификаты серверов FTPS, принятые человеком, — задаёт приложение (storage/FtpsCertificates), как Authenticator
interface CertificateStore {
    fun getAcceptedCertificate(host: String, port: Int): ServerCertificate?

    // Сертификат не подтверждён, подключения не будет. Возвращает текст ошибки для человека
    fun onCertificateRejected(rejection: CertificateRejection): String
}

enum class CertificateRejectReason {
    NOT_TRUSTED, // цепочку не подтвердила система: самоподписанный, неизвестный центр
    EXPIRED, // срок истёк или ещё не начался
    WRONG_NAME, // выдан на другое имя
    CHANGED, // не подтверждён и не тот, что принят раньше
}

data class CertificateRejection(
    val host: String,
    val port: Int,
    val certificate: ServerCertificate,
    val acceptedCertificate: ServerCertificate?,
    val reason: CertificateRejectReason,
)

// Сертификат не подтверждён. message — для лога, userMessage — для человека
class CertificateRejectedException(val rejection: CertificateRejection, val userMessage: String) :
    CertificateException(
        "Certificate of ${rejection.host}:${rejection.port} rejected (${rejection.reason}): " +
            rejection.certificate.fingerprint
    )

private const val MAX_CAUSES = 16 // цепочка с циклом не повесит

// Отказ в сертификате из цепочки причин (провайдер заворачивает его в FileSystemException); нет — null
fun Throwable.certificateRejectedException(): CertificateRejectedException? =
    generateSequence(this) { it.cause }.take(MAX_CAUSES).firstNotNullOfOrNull { it as? CertificateRejectedException }

// Проверка сертификата сервера FTPS, на одно соединение: принятый человеком — пускает сразу; иначе — как браузер:
// цепочка — системой Android (системные и пользовательские корневые), имя — по сертификату (commons-net имя не
// проверяет). Не прошёл — отказ с подробностями и текстом от CertificateStore; подтверждённый системой не запоминается
internal class StoreTrustManager(
    private val host: String,
    private val port: Int,
    private val store: CertificateStore,
    private val systemTrustManager: X509TrustManager,
) : X509TrustManager {
    @Volatile
    var rejectedException: CertificateRejectedException? = null
        private set

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
        throw CertificateException("Client certificates are not supported")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("Empty certificate chain")
        val certificate = ServerCertificate.of(leaf)
        val acceptedCertificate = store.getAcceptedCertificate(host, port)
        if (certificate == acceptedCertificate) return

        val failure = systemFailure(chain, authType, leaf) ?: return
        val reason = if (acceptedCertificate != null) CertificateRejectReason.CHANGED else failure
        val rejection = CertificateRejection(host, port, certificate, acceptedCertificate, reason)
        val exception = CertificateRejectedException(rejection, store.onCertificateRejected(rejection))
        rejectedException = exception
        throw exception
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrustManager.acceptedIssuers

    // Обычная проверка: прошла — null
    private fun systemFailure(
        chain: Array<out X509Certificate>,
        authType: String,
        leaf: X509Certificate,
    ): CertificateRejectReason? {
        try {
            systemTrustManager.checkServerTrusted(chain, authType)
        } catch (e: CertificateException) {
            val isExpired = generateSequence<Throwable>(e) { it.cause }.take(MAX_CAUSES)
                .any { it is CertificateExpiredException || it is CertificateNotYetValidException }
            return if (isExpired) CertificateRejectReason.EXPIRED else CertificateRejectReason.NOT_TRUSTED
        }
        return if (leaf.matchesHost(host)) null else CertificateRejectReason.WRONG_NAME
    }
}
