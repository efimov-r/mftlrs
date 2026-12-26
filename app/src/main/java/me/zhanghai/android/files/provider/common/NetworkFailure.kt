/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import com.hierynomus.protocol.transport.TransportException as SmbTransportException
import net.schmizz.sshj.connection.ConnectionException
import net.schmizz.sshj.transport.TransportException as SshTransportException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

// Что не так со связью с сервером — по цепочке причин. Общее для формы сервера (ServerConnectionProblem) и итоговой
// ошибки операции (FileError): один словарь сетевых признаков
enum class NetworkFailure {
    HOST_NOT_FOUND, // имя не нашлось
    NO_RESPONSE, // нет ответа: выключен, другая сеть, файрвол; соединение замолчало (noResponseError)
    REFUSED, // компьютер ответил, порт закрыт
    CONNECTION_LOST, // соединение было и оборвалось
}

private const val MAX_CAUSES = 16 // цепочка с циклом не повесит

// Исключение и его причины по порядку: провайдеры заворачивают исключения библиотек в свои (FileSystemException,
// ClientException)
fun Throwable.causeChain(): List<Throwable> = generateSequence(this) { it.cause }.take(MAX_CAUSES).toList()

// Сообщение самой глубокой причины, у которой оно есть: обычно — ответ системы или сервера
fun Throwable.deepestMessage(): String? =
    causeChain().mapNotNull { e -> e.message?.takeIf { it.isNotBlank() } }.lastOrNull()

internal fun List<Throwable>.messageHas(vararg parts: String): Boolean =
    any { e -> e.message?.let { message -> parts.any { it in message } } == true }

fun List<Throwable>.networkFailure(): NetworkFailure? =
    when {
        any { it is UnknownHostException } -> NetworkFailure.HOST_NOT_FOUND
        any { it is NoRouteToHostException || it is SocketTimeoutException } ||
            messageHas("ETIMEDOUT", "EHOSTUNREACH", "ENETUNREACH") -> NetworkFailure.NO_RESPONSE
        any { it is ConnectException } || messageHas("ECONNREFUSED") -> NetworkFailure.REFUSED
        any { it is SocketException || it is SshTransportException || it is ConnectionException ||
            it is SmbTransportException } ||
            // «unexpected end of stream» — OkHttp: сервер закрыл соединение посреди ответа (WebDAV после долгой паузы)
            messageHas("ECONNRESET", "EPIPE", "Connection reset", "Broken pipe", "unexpected end of stream") ->
            NetworkFailure.CONNECTION_LOST
        else -> null
    }
