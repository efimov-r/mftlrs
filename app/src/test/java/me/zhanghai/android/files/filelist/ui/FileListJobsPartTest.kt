/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FileListJobsPartTest {
    @Test
    fun collapsed_showsLast() {
        assertEquals(setOf(3, 4), shownJobIds(listOf(1, 2, 3, 4), count = 2, repeatedId = null))
    }

    @Test
    fun repeatedHidden_replacesFirstShown() {
        assertEquals(setOf(1, 4), shownJobIds(listOf(1, 2, 3, 4), count = 2, repeatedId = 1))
        assertEquals(setOf(1), shownJobIds(listOf(1, 2), count = 1, repeatedId = 1)) // под выделением видна одна
    }

    @Test
    fun repeatedShownOrGone_changesNothing() {
        assertEquals(setOf(3, 4), shownJobIds(listOf(1, 2, 3, 4), count = 2, repeatedId = 3))
        assertEquals(setOf(3, 4), shownJobIds(listOf(1, 2, 3, 4), count = 2, repeatedId = 9))
        assertEquals(setOf(1, 2), shownJobIds(listOf(1, 2), count = 2, repeatedId = 1))
    }
}
