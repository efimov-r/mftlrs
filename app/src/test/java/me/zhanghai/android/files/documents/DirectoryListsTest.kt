/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.documents

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.util.awaitUninterruptibly
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

private const val WAIT_MILLIS = 50L

class DirectoryListsTest {
    // Чтение номер N ждёт своего answer, как молчащий сервер; ответ — «N» или ошибка
    private class Read(val number: Int) {
        val answer = CountDownLatch(1)

        @Volatile
        var error: Exception? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reads = CopyOnWriteArrayList<Read>()

    @Volatile
    private var now = 1_000_000L

    private val lists = DirectoryLists<String>(
        scope, firstReadMillis = WAIT_MILLIS, repeatedReadMillis = WAIT_MILLIS, now = { now },
    )

    @After
    fun tearDown() {
        reads.forEach { it.answer.countDown() }
        scope.cancel()
    }

    private fun get(documentId: String = "1:/a"): DirectoryList<String> =
        lists.get(documentId) {
            val read = synchronized(reads) { Read(reads.size).also { reads += it } }
            runInterruptible(Dispatchers.IO) { read.answer.awaitUninterruptibly() }
            read.error?.let { throw it }
            listOf("${read.number}")
        }

    // Ответить на чтение, которого ждёт list, и дождаться его конца
    private fun answer(list: DirectoryList<String>, number: Int, error: Exception? = null) {
        runBlocking {
            withTimeout(5_000) {
                while (reads.size <= number) kotlinx.coroutines.delay(5)
                reads[number].error = error
                reads[number].answer.countDown()
                list.reading!!.join()
            }
        }
    }

    @Test
    fun quickFolder_isReadyAtOnce() {
        val quickLists = DirectoryLists<String>(scope, firstReadMillis = 5_000, now = { now })
        val list = quickLists.get("1:/a") { listOf("a") }

        assertEquals(listOf("a"), list.files)
        assertNull(list.reading)
    }

    @Test
    fun slowFolder_isReadingThenReady() {
        val reading = get()
        assertNotNull(reading.reading)
        assertTrue(reading.files.isEmpty())

        answer(reading, 0)
        val list = get()
        assertNull(list.reading)
        assertEquals(listOf("0"), list.files)
        assertEquals(1, reads.size)
    }

    @Test
    fun repeatedQuestions_readOnce() {
        val first = get()
        val second = get()
        assertSame(first.reading, second.reading)
        assertEquals(1, reads.size)
    }

    @Test
    fun differentFolders_doNotWaitForEachOther() {
        val a = get("1:/a")
        val b = get("1:/b")
        answer(b, 1)
        assertEquals(listOf("1"), get("1:/b").files)
        assertTrue(a.reading!!.isActive)
    }

    @Test
    fun oldList_isShownWhileReading() {
        answer(get(), 0)
        now += 10_000

        val list = get()
        assertNotNull(list.reading)
        assertEquals(listOf("0"), list.files)
        answer(list, 1)
        assertEquals(listOf("1"), get().files)
    }

    // Показать есть что — прежний список сразу, а не после долгого ожидания
    @Test
    fun repeatedRead_waitsLess() {
        val answer = CountDownLatch(1)
        val waitingLists = DirectoryLists<String>(
            scope, firstReadMillis = 5_000, repeatedReadMillis = WAIT_MILLIS, now = { now },
        )
        waitingLists.get("1:/a") { listOf("a") }
        now += 10_000

        val start = System.nanoTime()
        val list = waitingLists.get("1:/a") {
            runInterruptible(Dispatchers.IO) { answer.awaitUninterruptibly() }
            listOf("b")
        }
        val waitNanos = System.nanoTime() - start
        answer.countDown()
        assertNotNull(list.reading)
        assertEquals(listOf("a"), list.files)
        assertTrue(waitNanos < 2_500_000_000)
    }

    @Test
    fun failure_isAnswerToo() {
        val error = IOException("нет связи")
        answer(get(), 0, error)

        val list = get()
        assertNull(list.reading)
        assertSame(error, list.failure)
        assertTrue(list.files.isEmpty())
        now += 10_000
        answer(get(), 1)
        assertNull(get().failure)
    }

    // Библиотека сервера бросила CancellationException — папка не должна остаться «загружается» навсегда
    @Test
    fun cancellationInsideRead_isFailure() {
        answer(get(), 0, CancellationException())

        val list = get()
        assertNull(list.reading)
        assertTrue(list.failure is CancellationException)
    }
}
