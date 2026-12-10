/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.IOException
import java.net.SocketTimeoutException

// Ошибка «сервер не отвечает» — обычный IOException: сам SocketTimeoutException — это InterruptedIOException, его задачи
// filejob/ принимают за отмену и молча заканчивают. В причине — SocketTimeoutException: по нему ServerConnectionProblem
// узнаёт «Сервер не ответил»
fun noResponseError(timeoutMillis: Long, cause: Throwable? = null): IOException {
    val message = "No response from the server for ${timeoutMillis / 1000} s"
    val timeout = cause as? SocketTimeoutException ?: SocketTimeoutException(message).apply { initCause(cause) }
    return IOException(message, timeout)
}
