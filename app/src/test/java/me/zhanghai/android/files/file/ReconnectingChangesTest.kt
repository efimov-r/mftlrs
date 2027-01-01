/*
 * Copyright (c) 2027 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.provider.common.ConnectionPathObservable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class ReconnectingChangesTest {
    private val isShown = MutableStateFlow(true)
    private val watches = mutableListOf<Watch>()
    private val failures = ArrayDeque<Exception>() // чем ответит следующая попытка; пусто — слежение начнётся
    private var attemptCount = 0
    private var changeCount = 0
    private var isEnded = false

    private class Watch : ConnectionPathObservable {
        override val connectionLoss: CompletableJob = Job()
        var observer: (() -> Unit)? = null
        var isClosed = false

        override fun addObserver(observer: () -> Unit) {
            this.observer = observer
        }

        override fun removeObserver(observer: () -> Unit) {
            this.observer = null
        }

        override fun close() {
            isClosed = true
        }
    }

    private fun collect(
        retryMillis: LongRange = 1L..4L,
        onObserve: (Watch) -> Unit = {},
        actions: suspend () -> Unit,
    ) = runBlocking {
        val job = launch {
            reconnectingChanges(isShown, retryMillis, { System.nanoTime() / 1_000_000 }) {
                attemptCount++
                failures.removeFirstOrNull()?.let { throw it }
                Watch().also {
                    watches += it
                    onObserve(it)
                }
            }.collect { changeCount++ }
            isEnded = true
        }
        withTimeout(5_000) { actions() }
        job.cancelAndJoin()
    }

    private suspend fun await(condition: () -> Boolean) {
        while (!condition()) delay(1)
    }

    @Test
    fun `изменение доходит, начало слежения — не изменение`() = collect {
        await { watches.size == 1 }
        delay(20)
        assertEquals(0, changeCount)
        watches[0].observer!!()
        await { changeCount == 1 }
    }

    @Test
    fun `связь оборвалась — слежение заново и одно изменение`() = collect {
        await { watches.size == 1 }
        watches[0].connectionLoss.complete()
        await { watches.size == 2 && changeCount == 1 }
        assertTrue(watches[0].isClosed)
        delay(20)
        assertEquals(1, changeCount)
        watches[1].observer!!()
        await { changeCount == 2 }
    }

    @Test
    fun `нет связи — повторять и молчать, пока не выйдет`() {
        val changesAtStart = mutableListOf<Int>()
        collect(onObserve = { changesAtStart += changeCount }) {
            await { watches.size == 1 }
            repeat(3) { failures += IOException(ConnectException()) }
            watches[0].connectionLoss.complete()
            await { changeCount == 1 }
            assertEquals(5, attemptCount)
            assertEquals(listOf(0, 0), changesAtStart)
        }
    }

    @Test
    fun `папку открыли без связи — связь появилась, сообщить`() {
        failures += IOException(ConnectException())
        collect {
            await { changeCount == 1 }
            assertEquals(2, attemptCount)
        }
    }

    @Test
    fun `папка не на экране — не пробовать, вернулись — сразу`() = collect(retryMillis = 60_000L..60_000L) {
        await { watches.size == 1 }
        isShown.value = false
        watches[0].connectionLoss.complete()
        await { watches[0].isClosed }
        delay(50)
        assertEquals(1, attemptCount)
        isShown.value = true
        await { changeCount == 1 }
        assertEquals(2, attemptCount)
    }

    @Test
    fun `ушли, пока ждали повтора, вернулись — сразу`() = collect(retryMillis = 60_000L..60_000L) {
        await { watches.size == 1 }
        watches[0].connectionLoss.complete()
        await { watches[0].isClosed }
        delay(20)
        assertEquals(1, attemptCount)
        isShown.value = false
        delay(20)
        isShown.value = true
        await { changeCount == 1 }
    }

    @Test
    fun `сервер отказал — не повторять`() {
        failures += IOException("STATUS_LOGON_FAILURE")
        collect {
            await { isEnded }
            assertEquals(1, attemptCount)
            assertEquals(0, changeCount)
        }
    }

    @Test
    fun `следить нельзя — не повторять`() {
        failures += UnsupportedOperationException()
        collect {
            await { isEnded }
            assertEquals(1, attemptCount)
        }
    }

    @Test
    fun `соединение рвётся сразу — всё реже`() =
        collect(retryMillis = 20L..10_000L, onObserve = { it.connectionLoss.complete() }) {
            delay(500)
            assertTrue("попыток: $attemptCount", attemptCount in 2..6) // через 20, 40, 80, 160 и 320 мс
        }

    @Test
    fun `папку закрыли — слежение закрыто`() {
        collect {
            await { watches.size == 1 }
            assertFalse(watches[0].isClosed)
        }
        assertTrue(watches[0].isClosed)
    }
}
