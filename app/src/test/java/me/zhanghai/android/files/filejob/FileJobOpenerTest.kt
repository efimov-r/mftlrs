/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Test

class FileJobOpenerTest {
    @Test
    fun ownScreenInFront_opensFromIt() {
        assertPlace(FileJobOpeningPlace.WINDOW, isResumed = true, isStarted = true)
        assertPlace(FileJobOpeningPlace.WINDOW, isResumed = true, isStarted = true, isFromWindow = false)
    }

    // Окно вопроса уходит, окно выбора приложения, шторка либо mftlrs сворачивают
    @Test
    fun ownScreenCovered_waits() {
        assertPlace(FileJobOpeningPlace.LATER, isStarted = true)
        assertPlace(FileJobOpeningPlace.LATER, isStarted = true, isFromWindow = false, sinceActivity = 100)
    }

    @Test
    fun ownScreensGone_notifies() {
        assertPlace(FileJobOpeningPlace.NOTIFICATION, sinceActivity = 100)
        assertPlace(FileJobOpeningPlace.NOTIFICATION, sinceActivity = 60_000)
    }

    @Test
    fun shortcut_opensRightAwayOnly() {
        assertPlace(FileJobOpeningPlace.OUTSIDE, isFromWindow = false, sinceActivity = 1_999)
        assertPlace(FileJobOpeningPlace.NOTIFICATION, isFromWindow = false, sinceActivity = 2_000)
    }

    @Test
    fun noScreensEver_notifies() {
        assertPlace(FileJobOpeningPlace.NOTIFICATION, isFromWindow = false, sinceActivity = null)
    }

    private fun assertPlace(
        expected: FileJobOpeningPlace,
        isResumed: Boolean = false,
        isStarted: Boolean = false,
        isFromWindow: Boolean = true,
        sinceActivity: Long? = 0,
    ) {
        assertEquals(expected, openingPlace(isResumed, isStarted, isFromWindow, sinceActivity))
    }
}
