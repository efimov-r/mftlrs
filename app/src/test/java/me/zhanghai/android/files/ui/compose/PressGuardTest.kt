/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PressGuardTest {
    @Test
    fun moved_waitsAfterLastMove() {
        val guard = MovedPressGuard()
        assertFalse(guard.canPress(1_000)) // ещё не на экране

        guard.onPositioned(Offset(0f, 100f), 1_000)
        guard.onPositioned(Offset(0f, 200f), 1_200)

        assertFalse(guard.canPress(1_499))
        assertTrue(guard.canPress(1_500))
    }

    @Test
    fun moved_samePlaceDoesNotRestart() {
        val guard = MovedPressGuard()
        guard.onPositioned(Offset(0f, 100f), 1_000)

        guard.onPositioned(Offset(0f, 100f), 1_250)

        assertTrue(guard.canPress(1_300))
    }

    @Test
    fun shown_waitsAndStopsWhenLeaving() {
        val guard = ShownPressGuard()
        assertFalse(guard.canPress(1_000))

        guard.onVisible(true, 1_000)
        guard.onVisible(true, 1_200) // уже виден

        assertFalse(guard.canPress(1_299))
        assertTrue(guard.canPress(1_300))

        guard.onVisible(false, 2_000)
        assertFalse(guard.canPress(2_001))
        assertFalse(guard.canPress(9_000))
    }
}
