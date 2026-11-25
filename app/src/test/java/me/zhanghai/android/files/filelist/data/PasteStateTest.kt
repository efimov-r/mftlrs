/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.add
import me.zhanghai.android.files.filelist.file
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasteStateTest {
    @Test
    fun copyMore_addsToCopied() {
        val state = PasteState()

        assertTrue(state.add(PasteMode.COPY, listOf(file("/d/a"))))
        assertTrue(state.add(PasteMode.COPY, listOf(file("/d/b"))))

        assertEquals(PasteMode.COPY, state.mode)
        assertEquals(listOf("a", "b"), state.files.map { it.name })
    }

    @Test
    fun sameFilesAgain_noChange() {
        val state = PasteState()
        state.add(PasteMode.MOVE, listOf(file("/d/a")))

        assertFalse(state.add(PasteMode.MOVE, listOf(file("/d/a"))))
    }

    @Test
    fun cutAfterCopy_replacesFiles() {
        val state = PasteState()
        state.add(PasteMode.COPY, listOf(file("/d/a"), file("/d/b")))

        assertTrue(state.add(PasteMode.MOVE, listOf(file("/d/a"))))

        assertEquals(PasteMode.MOVE, state.mode)
        assertEquals(listOf("a"), state.files.map { it.name })
    }

    @Test
    fun linkAfterCopy_replacesFiles() {
        val state = PasteState()
        state.add(PasteMode.COPY, listOf(file("/d/a")))

        assertTrue(state.add(PasteMode.LINK, listOf(file("/d/b"))))

        assertEquals(PasteMode.LINK, state.mode)
        assertEquals(listOf("b"), state.files.map { it.name })
    }

    @Test
    fun switchModeWithNoFiles_noChange() {
        val state = PasteState()

        assertFalse(state.add(PasteMode.COPY, emptyList()))
        assertEquals(PasteMode.COPY, state.mode)
    }
}
