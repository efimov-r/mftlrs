/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.awaitUninterruptibly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

class DirectoryReadsTest {
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val isShown = MutableStateFlow(true)
    private val reloads = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val stops = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val results = mutableListOf<Stateful<List<String>>>()

    // Чтение номер N ждёт answers[N] и прерыванию не поддаётся — как сокет OkHttp; ответ — «N» или ошибка
    private class Read(val number: Int) {
        val answer = CountDownLatch(1)

        @Volatile
        var error: IOException? = null
    }

    private val reads = CopyOnWriteArrayList<Read>()

    private suspend fun read(): List<String> {
        val read = Read(reads.size).also { reads += it }
        return runInterruptible(Dispatchers.IO) {
            read.answer.awaitUninterruptibly()
            read.error?.let { throw it }
            listOf("${read.number}")
        }
    }

    private fun collect(cachedFiles: List<String>?, actions: suspend () -> Unit) {
        runBlocking {
            val job = launch {
                directoryReads(changes, isShown, reloads, stops, cachedFiles, { read() }, { it }).toList(results)
            }
            try {
                until { reads.size == 1 }
                actions()
            } finally {
                reads.forEach { it.answer.countDown() } // иначе runBlocking ждал бы брошенные чтения
                job.cancel()
            }
        }
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(5) }

    // Дать брошенному чтению прийти, если оно всё-таки приходит
    private suspend fun settle() = delay(100)

    @Test
    fun reload_doesNotWaitForSilentRead() {
        collect(null) {
            reloads.emit(Unit)
            until { reads.size == 2 } // первое ещё не ответило
            reads[1].answer.countDown()
            until { results.lastOrNull() is Success }
        }

        assertEquals(Success(listOf("1")), results.last())
    }

    @Test
    fun answerOfAbandonedRead_isDropped() {
        collect(null) {
            reloads.emit(Unit)
            until { reads.size == 2 }
            reads[1].answer.countDown()
            until { results.lastOrNull() is Success }
            reads[0].answer.countDown()
            settle()
        }

        assertEquals(listOf<Stateful<List<String>>>(Success(listOf("1"))), results.filter { it is Success })
    }

    @Test
    fun errorOfAbandonedRead_isDropped() {
        collect(null) {
            reloads.emit(Unit)
            until { reads.size == 2 }
            reads[0].error = IOException("прервано")
            reads[0].answer.countDown()
            settle()
            reads[1].answer.countDown()
            until { results.lastOrNull() is Success }
        }

        assertTrue(results.none { it is Failure })
        assertEquals(Success(listOf("1")), results.last())
    }

    @Test
    fun stop_keepsPreviousFilesAtOnce() {
        collect(listOf("c")) {
            stops.emit(Unit) // сервер молчит, первое чтение не ответило
            until { results.size == 2 }
            reads[0].answer.countDown()
            settle()
        }

        assertEquals(listOf<Stateful<List<String>>>(Success(listOf("c")), Success(listOf("c"))), results)
    }

    @Test
    fun reloadAfterStop_startsWithPreviousFiles() {
        collect(listOf("c")) {
            stops.emit(Unit)
            until { results.size == 2 }
            reloads.emit(Unit)
            until { reads.size == 2 }
            reads[1].answer.countDown()
            until { results.size == 4 }
        }

        assertEquals(listOf(Loading(listOf("c")), Success(listOf("1"))), results.drop(2))
    }

    @Test
    fun changeWhileHidden_isReadWhenShown() {
        collect(null) {
            reads[0].answer.countDown()
            until { results.lastOrNull() is Success }
            isShown.value = false
            settle()
            changes.emit(Unit)
            settle()
            assertEquals(1, reads.size)
            isShown.value = true
            until { reads.size == 2 }
            reads[1].answer.countDown()
            until { results.lastOrNull() == Success(listOf("1")) }
        }
    }

    @Test
    fun error_keepsPreviousFiles() {
        val error = IOException("нет связи")
        collect(listOf("c")) {
            reads[0].error = error
            reads[0].answer.countDown()
            until { results.lastOrNull() is Failure }
        }

        assertEquals(listOf("c"), results.last().value)
    }
}
