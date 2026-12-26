/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagePressGuardTest {
    private var topId: Long? = 1L
    private val guard = PagePressGuard(topId = { topId })

    @Test
    fun newWindow_waits() {
        assertFalse(guard.canPress(1_000)) // ещё не нарисовано

        guard.onShown(1L, 1_000)

        assertFalse(guard.canPress(1_299))
        assertTrue(guard.canPress(1_300))
    }

    // Закрыли тапом — следующий тап приходит раньше, чем окно перерисуется
    @Test
    fun closed_stopsAtOnce() {
        guard.onShown(1L, 1_000)

        topId = null

        assertFalse(guard.canPress(5_000))
    }

    @Test
    fun nextPage_waitsAgain() {
        guard.onShown(1L, 1_000)

        topId = 2L
        assertFalse(guard.canPress(5_000))
        guard.onShown(2L, 5_020)

        assertFalse(guard.canPress(5_319))
        assertTrue(guard.canPress(5_320))
    }
}
