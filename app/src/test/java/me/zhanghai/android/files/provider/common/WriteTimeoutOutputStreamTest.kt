/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WriteTimeoutOutputStreamTest {
    // Запись в «мёртвый сокет»: висит, пока его не закроют, тогда — ошибка, как у сокета
    private class StuckOutputStream : OutputStream() {
        val closed = CountDownLatch(1)

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            closed.await()
            throw IOException("Socket closed")
        }

        override fun close() {
            closed.countDown()
        }
    }

    @Test
    fun stuckWriteFailsAsNoResponseAfterTimeout() {
        val stuck = StuckOutputStream()
        var timeouts = 0
        val stream = WriteTimeoutOutputStream(stuck, 100) {
            timeouts++
            stuck.close()
        }
        val start = System.nanoTime()
        try {
            stream.write(ByteArray(10))
            fail()
        } catch (e: IOException) {
            // Не InterruptedIOException: задачи с файлами приняли бы его за отмену и закончили молча
            assertFalse(e is InterruptedIOException)
            assertTrue(e.cause is SocketTimeoutException)
        }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 5_000)
        assertEquals(1, timeouts)
    }

    @Test
    fun afterTimeoutNextWriteFailsAtOnce() {
        val stuck = StuckOutputStream()
        val stream = WriteTimeoutOutputStream(stuck, 100) { stuck.close() }
        try {
            stream.write(1)
            fail()
        } catch (e: IOException) {
            // Ожидаемо
        }
        try {
            stream.write(ByteArray(10))
            fail()
        } catch (e: IOException) {
            assertTrue(e.cause is SocketTimeoutException)
        }
    }

    // Медленная, но живая связь не рвётся: срок — на часть записи, а не на всю
    @Test
    fun largeWriteGoesThroughInPartsWithoutTimeout() {
        val sink = ByteArrayOutputStream()
        var timeouts = 0
        val stream = WriteTimeoutOutputStream(sink, 1_000) { timeouts++ }
        val data = ByteArray(300 * 1024) { it.toByte() }
        stream.write(data)
        stream.close()
        assertArrayEquals(data, sink.toByteArray())
        assertEquals(0, timeouts)
    }

    @Test
    fun ordinaryErrorStaysAsIs() {
        val failing = object : OutputStream() {
            override fun write(b: Int) {
                throw IOException("Disk full")
            }
        }
        val stream = WriteTimeoutOutputStream(failing, 1_000) { fail() }
        try {
            stream.write(1)
            fail()
        } catch (e: IOException) {
            assertEquals("Disk full", e.message)
        }
    }
}
