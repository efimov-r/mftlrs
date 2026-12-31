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
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.awaitUninterruptibly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

private const val COPY_TIME = 1_000L // когда прочитана копия из кэша
private const val NOW = 1_000_000L

class DirectoryReadsTest {
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val isShown = MutableStateFlow(true)
    private val reloads = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val stops = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val returns = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val results = mutableListOf<DirectoryRead<String>>()
    private var now = NOW

    private val statefuls: List<Stateful<List<String>>>
        get() = results.map { it.stateful }

    private val lastStateful: Stateful<List<String>>?
        get() = results.lastOrNull()?.stateful

    // Чтение номер N ждёт answers[N] и прерыванию не поддаётся — как сокет OkHttp; ответ — «N» или ошибка
    private class Read(val number: Int) {
        val answer = CountDownLatch(1)

        @Volatile
        var error: IOException? = null
    }

    // Не просто IOException: её корутины между потоками подменяют копией (stack trace recovery), и ошибка — уже не та же
    private class NoConnectionException(val code: Int = 0) : IOException("нет связи")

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
        val copy = cachedFiles?.let { DirectoryCopy(it, COPY_TIME) }
        runBlocking {
            val job = launch {
                directoryReads(
                    changes, isShown, reloads, stops, returns, copy, { read() }, { it }, { now }
                ).toList(results)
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

    private suspend fun answer(number: Int, error: IOException? = null) {
        until { reads.size > number }
        reads[number].error = error
        reads[number].answer.countDown()
        until { results.lastOrNull()?.isAnswer == true }
    }

    // Повторить чтение и дождаться, что оно началось, а «читается» — на экране
    private suspend fun reload() {
        val readCount = reads.size
        reloads.emit(Unit)
        until { reads.size == readCount + 1 && lastStateful is Loading }
    }

    @Test
    fun reload_doesNotWaitForSilentRead() {
        collect(null) {
            reloads.emit(Unit)
            until { reads.size == 2 } // первое ещё не ответило
            reads[1].answer.countDown()
            until { lastStateful is Success }
        }

        assertEquals(Success(listOf("1")), lastStateful)
    }

    @Test
    fun answerOfAbandonedRead_isDropped() {
        collect(null) {
            reloads.emit(Unit)
            until { reads.size == 2 }
            reads[1].answer.countDown()
            until { lastStateful is Success }
            reads[0].answer.countDown()
            settle()
        }

        assertEquals(listOf<Stateful<List<String>>>(Success(listOf("1"))), statefuls.filter { it is Success })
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
            until { lastStateful is Success }
        }

        assertTrue(results.none { it.stateful is Failure || it.failure != null })
        assertEquals(Success(listOf("1")), lastStateful)
    }

    @Test
    fun stop_keepsPreviousFilesAtOnce() {
        collect(listOf("c")) {
            stops.emit(Unit) // сервер молчит, первое чтение не ответило
            until { results.size == 2 }
            reads[0].answer.countDown()
            settle()
        }

        assertEquals(listOf<Stateful<List<String>>>(Success(listOf("c")), Success(listOf("c"))), statefuls)
        assertEquals(listOf(true, false), results.map { it.isRereading })
        assertTrue(results.none { it.isAnswer }) // копия и стоп — не свежее чтение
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

        assertEquals(listOf(Loading(listOf("c")), Success(listOf("1"))), statefuls.drop(2))
    }

    @Test
    fun changeWhileHidden_isReadWhenShown() {
        collect(null) {
            reads[0].answer.countDown()
            until { lastStateful is Success }
            isShown.value = false
            settle()
            changes.emit(Unit)
            settle()
            assertEquals(1, reads.size)
            isShown.value = true
            until { reads.size == 2 }
            reads[1].answer.countDown()
            until { lastStateful == Success(listOf("1")) }
        }
    }

    // Чтение не вышло: прежний список, ошибка и время списка

    @Test
    fun error_keepsPreviousFilesAndTheirTime() {
        val error = NoConnectionException()
        collect(listOf("c")) { answer(0, error) }

        val result = results.last()
        assertEquals(Failure(listOf("c"), error), result.stateful)
        assertEquals(error, result.failure)
        assertEquals(COPY_TIME, result.readTimeMillis)
    }

    @Test
    fun retryAfterError_keepsErrorUntilSuccess() {
        val error = NoConnectionException()
        collect(listOf("c")) {
            answer(0, error)
            reload()
            val retrying = results.last()
            assertTrue(retrying.isRereading && retrying.failure == error)
            answer(1)
        }

        val result = results.last()
        assertEquals(Success(listOf("1")), result.stateful)
        assertNull(result.failure)
        assertEquals(NOW, result.readTimeMillis)
    }

    @Test
    fun stopOfRetry_returnsError() {
        val error = NoConnectionException()
        collect(listOf("c")) {
            answer(0, error)
            reload()
            stops.emit(Unit)
            until { lastStateful is Failure }
        }

        val result = results.last()
        assertEquals(Failure(listOf("c"), error), result.stateful)
        assertEquals(error, result.failure)
        assertTrue(!result.isRereading)
    }

    @Test
    fun firstErrorWithoutFiles_retryIsRereading() {
        collect(null) {
            answer(0, NoConnectionException())
            reload()
        }

        assertEquals(listOf(false, false, true), results.map { it.isRereading }) // с нуля, ошибка, повтор
        assertEquals(Loading(null), results[2].stateful)
        assertNull(results.last().readTimeMillis)
    }

    @Test
    fun missingDirectory_dropsPreviousFiles() {
        val error =
            DirectoryNotFoundException(linuxPath("/a"), MissingPlace.DIRECTORY, null, IOException("нет папки"))
        collect(listOf("c")) { answer(0, error) }

        val result = results.last()
        assertEquals(Failure(null, error), result.stateful)
        assertNull(result.readTimeMillis)
    }

    // Возврат в приложение

    @Test
    fun return_oldList_isReadAgain() {
        collect(null) {
            answer(0)
            now += RETURN_FRESH_MILLIS + 1
            returns.emit(Unit)
            until { reads.size == 2 }
        }
    }

    @Test
    fun return_freshList_isKept() {
        collect(null) {
            answer(0)
            now += RETURN_FRESH_MILLIS
            returns.emit(Unit)
            settle()
        }

        assertEquals(1, reads.size)
    }

    @Test
    fun return_clockSetBack_isReadAgain() {
        collect(null) {
            answer(0)
            now -= 60_000
            returns.emit(Unit)
            until { reads.size == 2 }
        }
    }

    @Test
    fun return_whileReading_doesNotStartAgain() {
        collect(listOf("c")) {
            returns.emit(Unit) // копия старая, но папка уже читается
            settle()
        }

        assertEquals(1, reads.size)
    }

    @Test
    fun return_errorWithoutFiles_isReadAgain() {
        collect(null) {
            answer(0, NoConnectionException())
            returns.emit(Unit)
            until { reads.size == 2 }
        }
    }

    // Папки больше нет: куда уйти

    private val upper = listOf("/a/b/c", "/a/b", "/a").map { linuxPath(it) }

    @Test
    fun nearestExisting_isFirstFromBelow() {
        val existing = nearestExistingDirectory(upper) { it.toString() != "/a/b/c" }

        assertEquals(linuxPath("/a/b"), existing)
    }

    @Test
    fun nearestExisting_noneExists_isNull() {
        assertNull(nearestExistingDirectory(upper) { false })
        assertNull(nearestExistingDirectory(emptyList()) { true })
    }

    @Test
    fun nearestExisting_unknown_stopsAsking() {
        val asked = mutableListOf<String>()

        val existing = nearestExistingDirectory(upper) {
            asked += it.toString()
            if (asked.size == 1) false else null // сервер замолчал
        }

        assertNull(existing)
        assertEquals(listOf("/a/b/c", "/a/b"), asked)
    }
}
