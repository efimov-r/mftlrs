/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java8.nio.file.AccessDeniedException
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import me.zhanghai.android.files.provider.ftp.client.CertificateRejectedException
import me.zhanghai.android.files.provider.sftp.client.HostKeyChangedException
import me.zhanghai.android.files.provider.sftp.client.SshAlgorithmsMismatchException
import net.schmizz.sshj.userauth.UserAuthException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

// Почему не удалось соединиться с сервером — для понятного текста в форме. Ищется по цепочке причин: провайдеры
// заворачивают исключения библиотек в свои (FileSystemException, ClientException)
internal enum class ServerConnectionProblem {
    NOT_FOUND, // имя не нашлось
    REFUSED, // компьютер ответил, порт закрыт
    NO_RESPONSE, // нет ответа: выключен, другая сеть, файрвол
    AUTHENTICATION, // вход не принят или нет доступа
    NO_FOLDER, // папки нет
    CERTIFICATE, // сертификат не прошёл проверку (WebDAV)
    CERTIFICATE_REJECTED, // сертификат FTPS не подтверждён — можно довериться (FtpsCertificates)
    HOST_KEY_CHANGED, // ключ сервера SSH сменился (SftpKnownHosts)
    OLD_SSH_ALGORITHMS, // у сервера SSH только устаревшие алгоритмы (SshAlgorithms)
    OTHER,
}

private const val MAX_CAUSES = 16 // цепочка с циклом не повесит

internal fun Throwable.serverConnectionProblem(): ServerConnectionProblem {
    val chain = causeChain()
    fun has(predicate: (Throwable) -> Boolean): Boolean = chain.any(predicate)
    fun messageHas(vararg parts: String): Boolean =
        chain.any { e -> e.message?.let { message -> parts.any { it in message } } == true }
    return when {
        has { it is HostKeyChangedException } -> ServerConnectionProblem.HOST_KEY_CHANGED
        has { it is SshAlgorithmsMismatchException } -> ServerConnectionProblem.OLD_SSH_ALGORITHMS
        has { it is CertificateRejectedException } -> ServerConnectionProblem.CERTIFICATE_REJECTED
        has { it is UnknownHostException } -> ServerConnectionProblem.NOT_FOUND
        has { it is CertificateException || it is CertPathValidatorException || it is SSLPeerUnverifiedException } ->
            ServerConnectionProblem.CERTIFICATE
        has { it is UserAuthException || it is AccessDeniedException } -> ServerConnectionProblem.AUTHENTICATION
        has { it is NoSuchFileException || it is NotDirectoryException } -> ServerConnectionProblem.NO_FOLDER
        has { it is NoRouteToHostException || it is SocketTimeoutException } ||
            messageHas("ETIMEDOUT", "EHOSTUNREACH", "ENETUNREACH") -> ServerConnectionProblem.NO_RESPONSE
        has { it is ConnectException } || messageHas("ECONNREFUSED") -> ServerConnectionProblem.REFUSED
        else -> ServerConnectionProblem.OTHER
    }
}

// «Ответ системы»: сообщение самой глубокой причины, у которой оно есть
internal fun Throwable.serverConnectionReason(): String =
    causeChain().mapNotNull { e -> e.message?.takeIf { it.isNotBlank() } }.lastOrNull() ?: javaClass.simpleName

// Показывать ли «Ответ системы»: не показывать, если он только повторяет адрес сервера — так Android отвечает на «имя не
// найдено», а пояснение выше уже называет этот адрес (владелец, 2026-12-06)
internal fun isServerConnectionReasonShown(reason: String, host: String): Boolean =
    !reason.trim().equals(host.trim().removeSurrounding("[", "]"), ignoreCase = true)

private fun Throwable.causeChain(): List<Throwable> = generateSequence(this) { it.cause }.take(MAX_CAUSES).toList()
