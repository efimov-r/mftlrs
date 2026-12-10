/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

// Срок на запись в сокет: SO_TIMEOUT ограничивает только чтение, а запись в мёртвое соединение ждёт, пока сдастся TCP
// (минуты). Пишет частями до WRITE_SIZE, на каждую — timeoutMillis: медленную связь не рвёт, только молчащую. По сроку
// onTimeout() вызывается из другого потока и должна сорвать зависшую запись — закрыть сокет; запись бросит
// noResponseError
class WriteTimeoutOutputStream(
    outputStream: OutputStream,
    private val timeoutMillis: Long,
    private val onTimeout: () -> Unit,
) : DelegateOutputStream(outputStream) {
    @Volatile
    private var isTimedOut = false

    @Throws(IOException::class)
    override fun write(b: Int) {
        withTimeout { super.write(b) }
    }

    @Throws(IOException::class)
    override fun write(b: ByteArray) {
        write(b, 0, b.size)
    }

    @Throws(IOException::class)
    override fun write(b: ByteArray, off: Int, len: Int) {
        var offset = off
        val end = off + len
        while (offset < end) {
            val length = (end - offset).coerceAtMost(WRITE_SIZE)
            withTimeout { super.write(b, offset, length) }
            offset += length
        }
    }

    @Throws(IOException::class)
    override fun flush() {
        withTimeout { super.flush() }
    }

    @Throws(IOException::class)
    override fun close() {
        withTimeout { super.close() } // TLS при закрытии ещё пишет close_notify
    }

    @Throws(IOException::class)
    private inline fun withTimeout(block: () -> Unit) {
        if (isTimedOut) throw noResponseError(timeoutMillis)
        val timeout = SCHEDULER.schedule(
            {
                isTimedOut = true
                onTimeout()
            },
            timeoutMillis,
            TimeUnit.MILLISECONDS,
        )
        try {
            block()
        } catch (e: IOException) {
            if (isTimedOut) throw noResponseError(timeoutMillis, e)
            throw e
        } finally {
            timeout.cancel(false)
        }
    }

    companion object {
        private const val WRITE_SIZE = 64 * 1024 // за 30 с — от ~2 КБ/с

        private val SCHEDULER = ScheduledThreadPoolExecutor(1) { runnable ->
            Thread(runnable, "WriteTimeoutOutputStream").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }
}
