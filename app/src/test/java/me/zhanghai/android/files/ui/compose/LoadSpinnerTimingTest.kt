/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadSpinnerTimingTest {
    private val timing = LoadSpinnerTiming()

    @Test
    fun fastData_noSpinner() {
        assertEquals(200L, timing.update(isWaiting = true, nowMillis = 0))

        assertNull(timing.update(isWaiting = false, nowMillis = 150))
        assertFalse(timing.isSpinnerShown)
    }

    @Test
    fun dataRightAfterSpinner_spinnerHoldsMinimum() {
        timing.update(isWaiting = true, nowMillis = 0)
        assertNull(timing.update(isWaiting = true, nowMillis = 200))
        assertTrue(timing.isSpinnerShown)

        assertEquals(450L, timing.update(isWaiting = false, nowMillis = 250))
        assertTrue(timing.isSpinnerShown)
        assertNull(timing.update(isWaiting = false, nowMillis = 700))
        assertFalse(timing.isSpinnerShown)
    }

    @Test
    fun slowData_spinnerGoesAtOnce() {
        timing.update(isWaiting = true, nowMillis = 0)
        timing.update(isWaiting = true, nowMillis = 200)

        assertNull(timing.update(isWaiting = false, nowMillis = 900))
        assertFalse(timing.isSpinnerShown)
    }

    @Test
    fun earlyWakeUp_waitsTheRest() {
        timing.update(isWaiting = true, nowMillis = 0)

        assertEquals(30L, timing.update(isWaiting = true, nowMillis = 170)) // отсчёт — от начала ожидания
        assertFalse(timing.isSpinnerShown)
    }

    @Test
    fun deferredBlock_countsFromWaitStart() {
        assertNull(timing.update(isWaiting = false, nowMillis = 0)) // страница ещё сдвигается

        assertEquals(200L, timing.update(isWaiting = true, nowMillis = 300))
        assertNull(timing.update(isWaiting = true, nowMillis = 500))
        assertTrue(timing.isSpinnerShown)
    }

    @Test
    fun waitingAgainAfterData_newDelay() {
        timing.update(isWaiting = true, nowMillis = 0)
        timing.update(isWaiting = true, nowMillis = 200)
        timing.update(isWaiting = false, nowMillis = 1_000)

        assertEquals(200L, timing.update(isWaiting = true, nowMillis = 1_100))
        assertFalse(timing.isSpinnerShown)
        assertNull(timing.update(isWaiting = true, nowMillis = 1_300))
        assertTrue(timing.isSpinnerShown)
    }

    @Test
    fun waitingAgainWhileHeld_spinnerStays() {
        timing.update(isWaiting = true, nowMillis = 0)
        timing.update(isWaiting = true, nowMillis = 200)
        timing.update(isWaiting = false, nowMillis = 300)

        assertNull(timing.update(isWaiting = true, nowMillis = 400))
        assertTrue(timing.isSpinnerShown)
    }
}
