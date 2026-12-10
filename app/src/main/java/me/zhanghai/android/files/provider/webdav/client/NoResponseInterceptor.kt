/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.webdav.client

import java.io.IOException
import java.net.SocketTimeoutException
import me.zhanghai.android.files.provider.common.noResponseError
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

// Сколько ждать сервер: соединение, каждое чтение и каждая запись в сокет. Медленную связь не рвёт, только молчащую —
// как у SMB, SFTP и FTP. У OkHttp по умолчанию — 10 с
internal const val TIMEOUT_MILLIS = 30_000L

// OkHttp бросает свои таймауты как SocketTimeoutException, а это InterruptedIOException — для filejob/ отмена:
// копирование молча исчезало. Здесь они становятся noResponseError — и у запроса, и при чтении тела ответа
internal object NoResponseInterceptor : Interceptor {
    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = try {
            chain.proceed(chain.request())
        } catch (e: SocketTimeoutException) {
            throw noResponseError(TIMEOUT_MILLIS, e)
        }
        val body = response.body ?: return response
        return response.newBuilder().body(NoResponseBody(body)).build()
    }
}

private class NoResponseBody(private val body: ResponseBody) : ResponseBody() {
    private val source: BufferedSource by lazy {
        object : ForwardingSource(body.source()) {
            @Throws(IOException::class)
            override fun read(sink: Buffer, byteCount: Long): Long =
                try {
                    super.read(sink, byteCount)
                } catch (e: SocketTimeoutException) {
                    throw noResponseError(TIMEOUT_MILLIS, e)
                }
        }.buffer()
    }

    override fun contentType(): MediaType? = body.contentType()

    override fun contentLength(): Long = body.contentLength()

    override fun source(): BufferedSource = source
}
