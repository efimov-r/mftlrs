/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class SearchRunsTest {
    private val reloads = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val stops = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val previousOfRuns = mutableListOf<List<String>>() // с чем начался каждый прогон
    private val results = mutableListOf<SearchRead<String>>()

    private val statefuls: List<Stateful<List<String>>>
        get() = results.map { it.stateful }

    // Чем кончается каждый прогон после порции «a»; прогонов больше, чем здесь, — остальные ещё идут
    private val ends = mutableListOf<Stateful<List<String>>>()
    private var part: List<String>? = listOf("a") // null — прогон не успел ничего найти

    private val noConnection = IOException("нет связи", ConnectException("refused"))

    // Прежние результаты, порция и конец прогона
    private fun search(previousFiles: List<String>): Flow<Stateful<List<String>>> {
        val end = ends.getOrNull(previousOfRuns.size)
        val part = part
        previousOfRuns += previousFiles
        return flow {
            emit(Loading(previousFiles))
            if (part != null) emit(Loading(part))
            emit(end ?: awaitCancellation())
        }
    }

    private fun collect(cached: SearchRead<String>?, actions: suspend () -> Unit) {
        runBlocking {
            val job = launch { searchRuns(reloads, stops, cached, ::search).toList(results) }
            settle()
            actions()
            job.cancel()
        }
    }

    private suspend fun settle() = repeat(20) { yield() }

    private suspend fun reload() {
        reloads.emit(Unit)
        settle()
    }

    private suspend fun stop() {
        stops.emit(Unit)
        settle()
    }

    @Test
    fun stop_keepsFoundAsResults() {
        collect(null) { stop() }

        val expected = listOf<Stateful<List<String>>>(
            Loading(emptyList()),
            Loading(listOf("a")),
            Success(listOf("a")),
        )
        assertEquals(expected, statefuls)
    }

    @Test
    fun reload_startsWithLastResults() {
        collect(null) { reload() }

        assertEquals(listOf(emptyList(), listOf("a")), previousOfRuns)
        assertEquals(Loading(listOf("a")), statefuls[2]) // прежние результаты — до первой порции нового прогона
    }

    @Test
    fun reloadAfterStop_startsWithFound() {
        collect(null) {
            stop()
            reload()
        }

        assertEquals(listOf(emptyList(), listOf("a")), previousOfRuns)
    }

    @Test
    fun cached_areResultsUntilReload() {
        val cached = SearchRead(Success(listOf("c")))
        collect(cached) {
            assertEquals(listOf(cached), results.toList())
            assertEquals(emptyList<List<String>>(), previousOfRuns.toList())
            reload()
        }

        assertEquals(listOf(listOf("c")), previousOfRuns)
    }

    // «Назад» к оборвавшемуся поиску: те же находки и та же причина, без нового обхода
    @Test
    fun cachedIncomplete_keepsFailure() {
        val cached = SearchRead(Failure(listOf("c"), noConnection), noConnection)
        collect(cached) {}

        assertEquals(listOf(cached), results)
        assertEquals(emptyList<List<String>>(), previousOfRuns)
    }

    @Test
    fun failure_keepsFoundAndReason() {
        ends += Failure(listOf("a", "b"), noConnection)
        collect(null) {}

        assertEquals(SearchRead(Failure(listOf("a", "b"), noConnection), noConnection), results.last())
        assertEquals(listOf(null, null, noConnection), results.map { it.failure }) // пока ищет — отметки нет
    }

    @Test
    fun retry_keepsReasonUntilEnd() {
        ends += Failure(listOf("a"), noConnection)
        ends += Success(listOf("a", "b"))
        collect(null) { reload() }

        val expected = listOf(
            SearchRead(Loading(listOf("a")), noConnection), // прежние результаты
            SearchRead(Loading(listOf("a")), noConnection), // порция повтора
            SearchRead(Success(listOf("a", "b"))),
        )
        assertEquals(expected, results.drop(3))
    }

    @Test
    fun stopOfRetry_keepsReason() {
        ends += Failure(listOf("a"), noConnection)
        collect(null) {
            reload()
            stop()
        }

        assertEquals(SearchRead(Failure(listOf("a"), noConnection), noConnection), results.last())
    }

    @Test
    fun retryWithoutConnection_keepsPreviousFiles() {
        part = null
        ends += Success(listOf("a", "b"))
        ends += Failure(emptyList(), noConnection)
        collect(null) { reload() }

        assertEquals(SearchRead(Failure(listOf("a", "b"), noConnection), noConnection), results.last())
    }

    // Папку поиска удалили: прежние находки — уже неправда
    @Test
    fun retryWithOtherError_dropsPreviousFiles() {
        val notFound = IOException("нет папки")
        part = null
        ends += Success(listOf("a", "b"))
        ends += Failure(emptyList(), notFound)
        collect(null) { reload() }

        assertEquals(SearchRead(Failure(emptyList<String>(), notFound), notFound), results.last())
    }

    // На экране была ошибка вместо списка: она держится до первой находки, а отметка посреди поиска не появляется
    @Test
    fun retryAfterNothingFound_failureUntilFirstPart() {
        ends += Failure(emptyList(), noConnection)
        collect(null) {
            reload()
            stop()
        }

        val expected = listOf(
            SearchRead(Loading(emptyList()), noConnection),
            SearchRead(Loading(listOf("a"))),
            SearchRead(Success(listOf("a"))),
        )
        assertEquals(expected, results.drop(3))
    }

    @Test
    fun stopOfRetryAfterNothingFound_returnsError() {
        part = null
        ends += Failure(emptyList(), noConnection)
        collect(null) {
            reload()
            stop()
        }

        assertEquals(SearchRead(Failure(emptyList<String>(), noConnection), noConnection), results.last())
    }
}
