/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val MIB = 1024 * 1024

class AbstractFileByteChannelTest {
    // Поддельный сервер: запрос записи уходит сразу, ответ проверяется только в await()
    private class FakeChannel(
        maxPendingWriteBytes: Int,
        maxWriteRequestSize: Int,
    ) : AbstractFileByteChannel(
        isAppend = false,
        maxPendingWriteBytes = maxPendingWriteBytes,
        maxWriteRequestSize = maxWriteRequestSize,
    ) {
        class Request(val position: Long, val data: ByteArray) {
            var error: IOException? = null
            var isAwaited = false
        }

        val requests = mutableListOf<Request>()
        val content = ByteArray(64)
        var syncWrites = 0
        var isFileClosed = false

        val unconfirmedRequests get() = requests.count { !it.isAwaited }

        override fun onWriteAsync(position: Long, source: ByteBuffer): WriteResponse {
            val data = ByteArray(source.remaining())
            source.get(data)
            val request = Request(position, data)
            requests += request
            return WriteResponse {
                request.isAwaited = true
                request.error?.let { throw it }
                data.copyInto(content, position.toInt())
            }
        }

        override fun onWrite(position: Long, source: ByteBuffer) {
            syncWrites++
            val length = source.remaining()
            source.get(content, position.toInt(), length)
        }

        override fun onTruncate(size: Long) {}

        override fun onSize(): Long = content.size.toLong()

        override fun onClose() {
            isFileClosed = true
        }
    }

    private fun bytes(range: IntRange) = ByteArray(range.count()) { (range.first + it).toByte() }

    @Test
    fun write_splitsIntoRequests_andKeepsData() {
        val channel = FakeChannel(maxPendingWriteBytes = 16, maxWriteRequestSize = 4)
        channel.write(ByteBuffer.wrap(bytes(0..9)))
        assertEquals(listOf(0L, 4L, 8L), channel.requests.map { it.position })
        assertEquals(listOf(4, 4, 2), channel.requests.map { it.data.size })
        assertEquals(10L, channel.position())

        channel.close()
        assertArrayEquals(bytes(0..9), channel.content.copyOf(10))
        assertTrue(channel.isFileClosed)
    }

    @Test
    fun write_waitsForOldest_whenWindowIsFull() {
        val channel = FakeChannel(maxPendingWriteBytes = 8, maxWriteRequestSize = 4)
        channel.write(ByteBuffer.wrap(bytes(0..7)))
        assertEquals(2, channel.unconfirmedRequests) // окно заполнено, никого не ждали

        channel.write(ByteBuffer.wrap(bytes(8..11)))
        assertTrue(channel.requests[0].isAwaited) // третий запрос дождался первого
        assertFalse(channel.requests[1].isAwaited)
        assertEquals(2, channel.unconfirmedRequests)
    }

    @Test
    fun close_throwsWriteError_andStillClosesFile() {
        val channel = FakeChannel(maxPendingWriteBytes = 16, maxWriteRequestSize = 4)
        channel.write(ByteBuffer.wrap(bytes(0..7)))
        val error = IOException("disk full")
        channel.requests[1].error = error

        try {
            channel.close()
            fail("close() должен бросить ошибку записи")
        } catch (e: IOException) {
            assertSame(error, e)
        }
        assertTrue(channel.isFileClosed)
    }

    @Test
    fun write_afterFailedWrite_throwsSameError() {
        val channel = FakeChannel(maxPendingWriteBytes = 4, maxWriteRequestSize = 4)
        channel.write(ByteBuffer.wrap(bytes(0..3)))
        val error = IOException("connection lost")
        channel.requests[0].error = error

        repeat(2) {
            try {
                channel.write(ByteBuffer.wrap(bytes(4..7)))
                fail("write() должен бросить ошибку прошлой записи")
            } catch (e: IOException) {
                assertSame(error, e)
            }
        }
        assertEquals(1, channel.requests.size) // после ошибки новые запросы не уходят
    }

    @Test
    fun sizeAndAwaitPendingWrites_waitForAllWrites() {
        val channel = FakeChannel(maxPendingWriteBytes = 16, maxWriteRequestSize = 4)
        channel.write(ByteBuffer.wrap(bytes(0..7)))
        channel.size()
        assertEquals(0, channel.unconfirmedRequests)

        channel.write(ByteBuffer.wrap(bytes(8..11)))
        channel.awaitPendingWrites()
        assertEquals(0, channel.unconfirmedRequests)
        assertFalse(channel.isFileClosed)
    }

    // Поддельный сервер для чтения: отвечает сразу, не больше maxResponseSize за запрос
    private class ReadChannel(
        val content: ByteArray,
        maxPendingReads: Int,
        val maxResponseSize: Int = Int.MAX_VALUE,
    ) : AbstractFileByteChannel(isAppend = false, maxPendingReads = maxPendingReads) {
        class Request(val position: Long, val size: Int)

        val requests = mutableListOf<Request>()
        var consumed = 0
        var cancelled = 0
        var maxInFlight = 0

        override fun onReadAsync(position: Long, size: Int, timeoutMillis: Long): Future<ByteBuffer> {
            requests += Request(position, size)
            maxInFlight = maxOf(maxInFlight, requests.size - consumed - cancelled)
            val start = position.toInt().coerceAtMost(content.size)
            val length = minOf(size, maxResponseSize, content.size - start)
            val future = object : CompletableFuture<ByteBuffer>() {
                override fun get(): ByteBuffer {
                    consumed++
                    return super.get()
                }

                override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
                    cancelled++
                    return super.cancel(mayInterruptIfRunning)
                }
            }
            future.complete(ByteBuffer.wrap(content, start, length).slice())
            return future
        }

        override fun onWrite(position: Long, source: ByteBuffer) = throw AssertionError()

        override fun onTruncate(size: Long) {}

        override fun onSize(): Long = content.size.toLong()

        fun readAll(): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteBuffer.allocate(64 * 1024)
            while (true) {
                buffer.clear()
                val length = read(buffer)
                if (length == -1) return output.toByteArray()
                output.write(buffer.array(), 0, length)
            }
        }
    }

    private fun fileContent(size: Int) = ByteArray(size) { (it * 31 + it / 7).toByte() }

    @Test
    fun read_sequential_growsWindow_andKeepsData() {
        val content = fileContent(6 * MIB + 100)
        val channel = ReadChannel(content, maxPendingReads = 4)
        assertArrayEquals(content, channel.readAll())
        assertEquals(4, channel.maxInFlight)
    }

    @Test
    fun read_serverLimitsResponse_noGaps_andRequestsShrink() {
        val content = fileContent(3 * MIB + 5)
        val channel = ReadChannel(content, maxPendingReads = 16, maxResponseSize = 256 * 1024)
        assertArrayEquals(content, channel.readAll())
        assertTrue(channel.requests.any { it.size == 256 * 1024 })
        assertTrue(channel.maxInFlight > 1)
    }

    @Test
    fun read_afterSeek_restartsWindow_andReadsFromNewPosition() {
        val content = fileContent(8 * MIB)
        val channel = ReadChannel(content, maxPendingReads = 4)
        channel.read(ByteBuffer.allocate(3 * MIB))
        channel.read(ByteBuffer.allocate(MIB)) // окно уже выросло

        channel.position(6L * MIB)
        val requestsBeforeRead = channel.requests.size
        val buffer = ByteBuffer.allocate(100)
        channel.read(buffer)
        assertArrayEquals(content.copyOfRange(6 * MIB, 6 * MIB + 100), buffer.array())
        val afterSeek = channel.requests.drop(requestsBeforeRead)
        assertEquals(6L * MIB, afterSeek.first().position)
        assertEquals(2, afterSeek.size) // как с одним чтением наперёд: сам запрос и ещё один
    }

    @Test
    fun read_withDefaultWindow_readsAheadOnce() {
        val content = fileContent(5 * MIB)
        val channel = ReadChannel(content, maxPendingReads = 1, maxResponseSize = 300 * 1024)
        assertArrayEquals(content, channel.readAll())
        assertEquals(1, channel.maxInFlight)
        assertTrue(channel.requests.all { it.size == MIB }) // без запросов наперёд короткий ответ размер не меняет
    }

    // Поддельный сервер с задержкой ответа; с запроса silentFrom — молчит, как оборванное соединение
    private class DelayedChannel(
        val content: ByteArray,
        val delayMillis: Long,
        readTimeoutMillis: Long,
        val silentFrom: Int = Int.MAX_VALUE,
        val isSmbjStyle: Boolean = false,
    ) : AbstractFileByteChannel(isAppend = false, maxPendingReads = 4, readTimeoutMillis = readTimeoutMillis) {
        var requests = 0
        var timeouts = 0

        override fun onReadAsync(position: Long, size: Int, timeoutMillis: Long): Future<ByteBuffer> {
            val index = requests++
            if (index >= silentFrom) {
                return if (isSmbjStyle) SmbjSilentFuture() else CompletableFuture()
            }
            val start = position.toInt().coerceAtMost(content.size)
            val length = minOf(size, content.size - start)
            return CompletableFuture.supplyAsync(
                { ByteBuffer.wrap(content, start, length).slice() },
                CompletableFuture.delayedExecutor(delayMillis, TimeUnit.MILLISECONDS),
            )
        }

        override fun onReadTimeout() {
            timeouts++
        }

        override fun onWrite(position: Long, source: ByteBuffer) = throw AssertionError()

        override fun onTruncate(size: Long) {}

        override fun onSize(): Long = content.size.toLong()

        fun readAll(): Int {
            val buffer = ByteBuffer.allocate(64 * 1024)
            var total = 0
            while (true) {
                buffer.clear()
                val length = read(buffer)
                if (length == -1) return total
                total += length
            }
        }
    }

    // smbj сообщает о таймауте не TimeoutException, а ExecutionException с ним внутри
    private class SmbjSilentFuture : Future<ByteBuffer> {
        override fun cancel(mayInterruptIfRunning: Boolean) = false
        override fun isCancelled() = false
        override fun isDone() = false
        override fun get(): ByteBuffer = throw AssertionError("без срока не ждать")
        override fun get(timeout: Long, unit: TimeUnit): ByteBuffer {
            Thread.sleep(unit.toMillis(timeout))
            throw ExecutionException(RuntimeException(TimeoutException("Timeout expired")))
        }
    }

    @Test
    fun read_slowButAnswering_noTimeout() {
        // каждый ответ — 60 мс, всё чтение дольше срока 150 мс: срок считается от запроса, а не от начала
        val channel = DelayedChannel(fileContent(6 * MIB), delayMillis = 60, readTimeoutMillis = 150)
        assertEquals(6 * MIB, channel.readAll())
        assertEquals(0, channel.timeouts)
    }

    @Test
    fun read_silentServer_timesOut() {
        val channel = DelayedChannel(fileContent(4 * MIB), delayMillis = 1, readTimeoutMillis = 100, silentFrom = 1)
        assertReadTimeout(channel)
    }

    // Задачи с файлами принимают InterruptedIOException (а SocketTimeoutException — он) за отмену и молча
    // завершаются, поэтому снаружи — обычный IOException, а SocketTimeoutException — причина
    private fun assertReadTimeout(channel: DelayedChannel) {
        try {
            channel.readAll()
            fail("молчащий сервер должен дать ошибку")
        } catch (e: IOException) {
            assertFalse(e is InterruptedIOException)
            assertTrue(e.cause is SocketTimeoutException)
            assertEquals(1, channel.timeouts)
        }
    }

    @Test
    fun read_silentServer_smbjStyle_timesOut() {
        val channel = DelayedChannel(
            fileContent(4 * MIB), delayMillis = 1, readTimeoutMillis = 100, silentFrom = 1, isSmbjStyle = true,
        )
        assertReadTimeout(channel)
    }

    @Test
    fun write_withoutWindow_isSynchronous() {
        val channel = FakeChannel(maxPendingWriteBytes = 0, maxWriteRequestSize = 4)
        channel.write(ByteBuffer.wrap(bytes(0..9)))
        assertEquals(1, channel.syncWrites)
        assertTrue(channel.requests.isEmpty())
        assertArrayEquals(bytes(0..9), channel.content.copyOf(10))
    }
}