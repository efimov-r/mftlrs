/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.ftp.client.CertificateRejectReason
import me.zhanghai.android.files.provider.ftp.client.CertificateRejection
import me.zhanghai.android.files.provider.ftp.client.CertificateStore
import me.zhanghai.android.files.provider.ftp.client.Protocol
import me.zhanghai.android.files.provider.ftp.client.ServerCertificate
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

// Сертификаты серверов FTPS, принятые человеком (владелец, 2026-12-06, вариант «А»): сертификат, который система Android
// не подтвердила (самоподписанный, на другое имя, просрочен), принимается только кнопкой «Доверять этому сертификату» —
// в форме или на странице сервера — и дальше сверяется. Подтверждённый системой не запоминается: плановая замена
// (Let's Encrypt — раз в 2–3 месяца) не выглядит подменой. По адресу и порту; забывается, когда на адрес не осталось
// серверов (`forgetUnused`); отвергнутый ждёт решения в памяти. Файл SharedPreferences: «host:port» → сертификат
// (DER, Base64)
internal object FtpsCertificates : CertificateStore {
    private const val LOG_TAG = "FtpsCertificates"
    private const val PREFERENCES_NAME = "ftps_certificates"

    private val preferences: SharedPreferences by lazy {
        application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    private val _state: MutableStateFlow<FtpsCertificatesState> by lazy {
        MutableStateFlow(FtpsCertificatesState(accepted = load()))
    }
    val state: StateFlow<FtpsCertificatesState>
        get() = _state

    fun id(host: String, port: Int): String = "${host.lowercase(Locale.ROOT)}:$port"

    override fun getAcceptedCertificate(host: String, port: Int): ServerCertificate? =
        _state.value.accepted[id(host, port)]

    override fun onCertificateRejected(rejection: CertificateRejection): String {
        val id = id(rejection.host, rejection.port)
        _state.update { it.copy(rejected = it.rejected + (id to rejection)) }
        Log.w(LOG_TAG, "Сертификат $id не подтверждён (${rejection.reason}): ${rejection.certificate.fingerprint}")
        val address = "${rejection.host}:${rejection.port}"
        val certificate = rejection.certificate.displayText
        return when (val accepted = rejection.acceptedCertificate) {
            null -> application.getString(
                R.string.storage_ftps_certificate_rejected, address, rejection.reason.text, certificate,
            )
            else -> application.getString(
                R.string.storage_ftps_certificate_changed, address, accepted.displayText, certificate,
            )
        }
    }

    // «Доверять этому сертификату» в форме или на странице сервера: отвергнутый для этого адреса
    fun accept(host: String, port: Int) {
        val id = id(host, port)
        val certificate = _state.value.rejected[id]?.certificate ?: return
        _state.update { it.copy(accepted = it.accepted + (id to certificate), rejected = it.rejected - id) }
        preferences.edit { putString(id, certificate.data) }
        Log.i(LOG_TAG, "Сертификат $id принят: ${certificate.fingerprint}")
    }

    // После правки списка хранилищ (владелец, 2026-12-06): доверие живёт вместе с сервером, как ключ SFTP, — принятые
    // сертификаты адресов, на которые не осталось серверов FTPS и FTPES, забыть; добавят сервер туда снова — спросим
    // снова. Принятый в форме сохраняется вместе с сервером: правка списка — уже после сохранения. Отвергнутые не
    // трогаем: форма нового сервера держит свой до «Доверять», а сервера в списке у неё ещё нет
    fun forgetUnused() {
        val usedIds = Settings.STORAGES.valueCompat.filterIsInstance<FtpServer>()
            .filter { it.authority.protocol != Protocol.FTP }
            .mapTo(HashSet()) { id(it.authority.host, it.authority.port) }
        val unusedIds = _state.value.accepted.keys - usedIds
        if (unusedIds.isEmpty()) return

        _state.update { it.copy(accepted = it.accepted - unusedIds) }
        preferences.edit { unusedIds.forEach { remove(it) } }
        Log.i(LOG_TAG, "Забыты сертификаты адресов без серверов: $unusedIds")
    }

    private fun load(): Map<String, ServerCertificate> =
        preferences.all.mapNotNull { (id, value) -> (value as? String)?.let { id to ServerCertificate(it) } }.toMap()
}

internal data class FtpsCertificatesState(
    val accepted: Map<String, ServerCertificate> = emptyMap(),
    val rejected: Map<String, CertificateRejection> = emptyMap(), // не подтверждён — ждёт «Доверять этому сертификату»
)

// «mftlrs-ftps-1 · SHA-256 D6:9B:…»
internal val ServerCertificate.displayText: String
    get() = "$subjectName · SHA-256 $fingerprint"

internal val CertificateRejectReason.text: String
    get() = application.getString(
        when (this) {
            CertificateRejectReason.NOT_TRUSTED -> R.string.storage_ftps_certificate_reason_not_trusted
            CertificateRejectReason.EXPIRED -> R.string.storage_ftps_certificate_reason_expired
            CertificateRejectReason.WRONG_NAME -> R.string.storage_ftps_certificate_reason_wrong_name
            CertificateRejectReason.CHANGED -> R.string.storage_ftps_certificate_reason_changed
        }
    )
