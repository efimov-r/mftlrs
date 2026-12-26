/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class FileJobPauserTest {
    private val states = LinkedBlockingQueue<String>() // состояние при каждом onChange
    private val pauser: FileJobPauser = FileJobPauser { states += stateName() }

    @Test
    fun notPaused_goesOn() {
        assertFalse(pauser.awaitResume())

        assertNull(pauser.state)
        assertTrue(states.isEmpty())
    }

    @Test
    fun paused_standsUntilResumed() {
        pauser.pause()
        assertState("PAUSING")

        val job = JobThread { pauser.awaitResume() }
        assertState("PAUSED")
        assertTrue(job.isStanding)

        pauser.resume()
        assertEquals(true, job.result())
        assertState("null")
    }

    // «Продолжить» раньше, чем операция дошла до точки
    @Test
    fun resumedWhilePausing_goesOn() {
        pauser.pause()
        pauser.resume()

        assertFalse(pauser.awaitResume())
    }

    // ✕ ещё раз сразу после «Продолжить»: поток мог и не проснуться между ними
    @Test
    fun pausedAgainAtOnce_standsAgain() {
        val isOver = AtomicBoolean()
        val job = JobThread { while (!isOver.get()) pauser.awaitResume() }

        repeat(1000) {
            pauser.pause()
            awaitPaused()
            pauser.resume()
        }

        isOver.set(true)
        job.result()
        assertNull(pauser.state)
    }

    @Test
    fun canceledOnPause_goesOnAndNeverStands() {
        pauser.pause()
        val job = JobThread { pauser.awaitResume() }
        awaitPaused()

        pauser.release()
        job.result()

        pauser.pause()
        assertNull(pauser.state)
        assertFalse(pauser.awaitResume())
    }

    // Прерывание остаётся: остановит проверка после awaitResume
    @Test
    fun interruptedOnPause_keepsInterruption() {
        pauser.pause()
        val job = JobThread {
            pauser.awaitResume()
            Thread.interrupted()
        }
        awaitPaused()

        job.interrupt()

        assertEquals(true, job.result())
    }

    // Окно вопроса открыто: операция и так стоит, «Приостанавливается…» висело бы до ответа
    @Test
    fun pausedDuringQuestion_isPausedAtOnce() {
        pauser.whileStanding {
            pauser.pause()
            assertState("PAUSED")
        }

        val job = JobThread { pauser.awaitResume() }
        assertState("PAUSED")
        pauser.resume()
        assertEquals(true, job.result())
    }

    private fun stateName(): String = pauser.state.toString()

    private fun assertState(name: String) = assertEquals(name, states.poll(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))

    private fun awaitPaused() {
        val endNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MILLIS)
        while (pauser.state != FileJobPause.PAUSED) {
            assertTrue(System.nanoTime() < endNanos)
            Thread.yield()
        }
    }

    // Поток операции: block — её работа
    private class JobThread(block: () -> Any) {
        private var value: Any? = null
        private val done = CountDownLatch(1)
        private val thread = Thread {
            value = block()
            done.countDown()
        }.apply {
            isDaemon = true
            start()
        }

        val isStanding: Boolean
            get() = !done.await(STANDING_MILLIS, TimeUnit.MILLISECONDS)

        fun interrupt() = thread.interrupt()

        fun result(): Any? {
            assertTrue(done.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
            return value
        }
    }
}

private const val STANDING_MILLIS = 5L
private const val TIMEOUT_MILLIS = 5000L
