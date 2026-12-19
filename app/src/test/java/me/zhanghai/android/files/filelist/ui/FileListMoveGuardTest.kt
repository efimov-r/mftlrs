/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListMoveGuardTest {
    private val guard = FileListMoveGuard()
    private var shown: Map<Any, IntOffset> = emptyMap() // раскладка на экране

    // Строки списка сверху вниз, высота 100
    private fun rows(vararg keys: String, top: Int = 0): Map<Any, IntOffset> =
        keys.withIndex().associate { (index, key) -> key to IntOffset(0, top + index * ROW_HEIGHT) }

    // Новые данные и раскладка по ним, как в кадре: SideEffect до измерения, snapshotFlow после
    private fun show(data: List<String>, layout: Map<Any, IntOffset>, millis: Long): Int {
        guard.onData(data) { shown }
        shown = layout
        return guard.onLayout(millis) { layout }
    }

    @Test
    fun insertAbove_rowsBelowBlocked_rowsAboveNot() {
        show(listOf("a", "b", "c", "d"), rows("a", "b", "c", "d"), 0)

        val count = show(listOf("a", "new", "b", "c", "d"), rows("a", "new", "b", "c", "d"), 1_000)

        assertEquals(4, count)
        assertTrue(guard.canPress("a", 1_050))
        assertFalse(guard.canPress("new", 1_050))
        assertFalse(guard.canPress("c", 1_250))
        assertTrue(guard.canPress("c", 1_000 + MOVE_GUARD_MILLIS))
    }

    @Test
    fun changeBelowScreenOrInPlace_noBlock() {
        show(listOf("a", "b"), rows("a", "b"), 0)

        val count = show(listOf("a", "b", "z"), rows("a", "b"), 1_000) // «z» ниже экрана, у «b» другой размер

        assertEquals(0, count)
        assertTrue(guard.canPress("a", 1_010))
        assertTrue(guard.canPress("b", 1_010))
    }

    @Test
    fun removal_nextRowMovesUpBlocked() {
        show(listOf("a", "b", "c"), rows("a", "b", "c"), 0)

        show(listOf("a", "c"), rows("a", "c"), 1_000)

        assertTrue(guard.canPress("a", 1_100))
        assertEquals(100L, guard.movedAgo("c", 1_100))
    }

    @Test
    fun scrollWithoutDataChange_noBlock() {
        show(listOf("a", "b", "c"), rows("a", "b", "c"), 0)

        val count = guard.onLayout(1_000) { rows("a", "b", "c", top = -40) }

        assertEquals(0, count)
        assertTrue(guard.canPress("b", 1_010))
    }

    @Test
    fun sameData_notCompared() {
        val data = listOf("a", "b")
        show(data, rows("a", "b"), 0)

        guard.onData(data) { rows("x") }

        assertEquals(0, guard.onLayout(1_000) { rows("b", "a") })
    }

    @Test
    fun newFolder_allRowsBlocked() {
        show(listOf("a", "b"), rows("a", "b"), 0)

        show(listOf("x", "y"), rows("x", "y"), 1_000)

        assertFalse(guard.canPress("x", 1_299))
        assertFalse(guard.canPress("y", 1_100))
        assertTrue(guard.canPress("y", 1_300))
    }

    @Test
    fun pressWaitingWhileRowsMoved_blocked() {
        show(listOf("a", "b"), rows("a", "b"), 0)

        show(listOf("new", "a", "b"), rows("new", "a", "b"), 1_000)

        assertFalse(guard.canPress("a", 990)) // нажатие ждало обработки, пока строки сдвигались
    }

    @Test
    fun twoChangesBeforeLayout_comparedWithFirst() {
        show(listOf("a", "b", "c"), rows("a", "b", "c"), 0)

        guard.onData(listOf("a", "x", "b", "c")) { shown }
        guard.onData(listOf("a", "b", "c")) { rows("a", "x", "b", "c") } // второй раз раскладку не берёт
        val count = guard.onLayout(1_000) { rows("a", "b", "c") }

        assertEquals(0, count)
    }

    private companion object {
        const val ROW_HEIGHT = 100
    }
}
