/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import me.zhanghai.android.files.log.Logger
import java.io.IOException
import java.net.SocketTimeoutException

private val log = Logger("Provider")

// Ошибка «сервер не отвечает» — обычный IOException: сам SocketTimeoutException — это InterruptedIOException, его задачи
// filejob/ принимают за отмену и молча заканчивают. В причине — SocketTimeoutException: по нему ServerConnectionProblem
// узнаёт «Сервер не ответил». Журнал: W — одна точка для SMB, SFTP, FTP и WebDAV; адреса здесь нет, он — в строке
// операции рядом
fun noResponseError(timeoutMillis: Long, cause: Throwable? = null): IOException {
    val message = "No response from the server for ${timeoutMillis / 1000} s"
    log.w { "Сервер не ответил за ${timeoutMillis / 1000} с" + cause?.let { ": $it" }.orEmpty() }
    val timeout = cause as? SocketTimeoutException ?: SocketTimeoutException(message).apply { initCause(cause) }
    return IOException(message, timeout)
}
