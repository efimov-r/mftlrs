/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListOpenWaitTest {
    private val wait = FileListOpenWait()

    @Test
    fun chooserShownThenAppChosen_frozenThenGoneAtOnce() {
        wait.start(0)
        wait.onPause()
        wait.onFocusLost(150)

        assertEquals(OpenWaitPhase.FROZEN, wait.phase)
        assertTrue(wait.isBlockingTouches)

        wait.onStop()

        assertEquals(OpenWaitPhase.IDLE, wait.phase)
    }

    @Test
    fun chooserClosed_leavesWithFade() {
        wait.start(0)
        wait.onPause()
        wait.onFocusLost(150)

        wait.onResume()

        assertEquals(OpenWaitPhase.LEAVING, wait.phase)
        assertFalse(wait.isBlockingTouches)
        wait.onFocusGained() // уже гаснет
        assertEquals(OpenWaitPhase.LEAVING, wait.phase)
        wait.onLeft()
        assertEquals(OpenWaitPhase.IDLE, wait.phase)
    }

    @Test
    fun focusBackFirst_leavesWithFade() {
        wait.start(0)
        wait.onFocusLost(150) // шторка

        wait.onFocusGained()

        assertEquals(OpenWaitPhase.LEAVING, wait.phase)
    }

    @Test
    fun noApp_goneAtOnce() {
        wait.start(0)

        wait.onLaunchFailed()

        assertEquals(OpenWaitPhase.IDLE, wait.phase)
    }

    @Test
    fun resumedWithoutPause_keepsWaiting() {
        wait.start(0)

        wait.onResume()

        assertEquals(OpenWaitPhase.WAITING, wait.phase)
    }

    @Test
    fun launchFailedAfterPause_resumeLeaves() {
        wait.start(0)
        wait.onPause()

        wait.onResume() // приложение упало, не показавшись

        assertEquals(OpenWaitPhase.LEAVING, wait.phase)
    }

    @Test
    fun timeout_onlyWhileWaiting() {
        wait.start(0)
        wait.onFocusLost(150)

        wait.onTimeout()

        assertEquals(OpenWaitPhase.FROZEN, wait.phase) // под окном выбора не гаснет само

        wait.onStop()
        wait.start(20_000)
        wait.onTimeout()

        assertEquals(OpenWaitPhase.LEAVING, wait.phase)
    }

    @Test
    fun idle_ignoresWindowSignals() {
        wait.onPause()
        wait.onFocusLost(0)
        wait.onFocusGained()
        wait.onResume()
        wait.onStop()

        assertEquals(OpenWaitPhase.IDLE, wait.phase)
        assertFalse(wait.isBlockingTouches)
    }
}
