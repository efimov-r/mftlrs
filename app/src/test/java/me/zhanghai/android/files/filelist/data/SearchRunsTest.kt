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
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchRunsTest {
    private val reloads = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val stops = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val previousOfRuns = mutableListOf<List<String>>() // с чем начался каждый прогон
    private val results = mutableListOf<Stateful<List<String>>>()

    // Прогон, который ещё идёт: прежние результаты, одна порция «a» и ждёт
    private fun runningSearch(previousFiles: List<String>): Flow<Stateful<List<String>>> {
        previousOfRuns += previousFiles
        return flow {
            emit(Loading(previousFiles))
            emit(Loading(listOf("a")))
            awaitCancellation()
        }
    }

    private fun collect(cachedFiles: List<String>?, actions: suspend () -> Unit) {
        runBlocking {
            val job = launch { searchRuns(reloads, stops, cachedFiles, ::runningSearch).toList(results) }
            settle()
            actions()
            job.cancel()
        }
    }

    private suspend fun settle() = repeat(20) { yield() }

    @Test
    fun stop_keepsFoundAsResults() {
        collect(null) {
            stops.emit(Unit)
            settle()
        }

        val expected = listOf<Stateful<List<String>>>(
            Loading(emptyList()),
            Loading(listOf("a")),
            Success(listOf("a")),
        )
        assertEquals(expected, results)
    }

    @Test
    fun reload_startsWithLastResults() {
        collect(null) {
            reloads.emit(Unit)
            settle()
        }

        assertEquals(listOf(emptyList(), listOf("a")), previousOfRuns)
        assertEquals(Loading(listOf("a")), results[2]) // прежние результаты — до первой порции нового прогона
    }

    @Test
    fun reloadAfterStop_startsWithFound() {
        collect(null) {
            stops.emit(Unit)
            settle()
            reloads.emit(Unit)
            settle()
        }

        assertEquals(listOf(emptyList(), listOf("a")), previousOfRuns)
    }

    @Test
    fun cachedFiles_areResultsUntilReload() {
        collect(listOf("c")) {
            assertEquals(listOf<Stateful<List<String>>>(Success(listOf("c"))), results.toList())
            assertEquals(emptyList<List<String>>(), previousOfRuns.toList())
            reloads.emit(Unit)
            settle()
        }

        assertEquals(listOf(listOf("c")), previousOfRuns)
    }
}
