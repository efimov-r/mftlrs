/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileJobProgressTest {
    @Test
    fun running_shownAfterDelay() {
        val states = listOf(state(1, start = 1_000))

        assertShown(states, now = 1_000, ids = emptyList(), change = 1_500)
        assertShown(states, now = 1_499, ids = emptyList(), change = 1_500)
        assertShown(states, now = 1_500, ids = listOf(1), change = null)
        assertShown(states, now = 100_000, ids = listOf(1), change = null)
    }

    @Test
    fun opening_shownSooner() {
        val opening = state(1, start = 1_000, showDelay = OPEN_SHOW_DELAY_MILLIS)
        val states = listOf(opening, state(2, start = 1_000))

        assertShown(states, now = 1_199, ids = emptyList(), change = 1_200)
        assertShown(states, now = 1_200, ids = listOf(1), change = 1_500)
        assertShown(states, now = 1_500, ids = listOf(1, 2), change = null)
    }

    @Test
    fun fastOpening_neverShown() {
        val state = state(
            1, start = 1_000, end = 1_199, result = FileJobResult.Done(0), showDelay = OPEN_SHOW_DELAY_MILLIS
        )

        assertShown(listOf(state), now = 1_250, ids = emptyList(), change = null)
        assertTrue(state.isOver(1_199))
    }

    @Test
    fun fastDone_neverShown() {
        val state = state(1, start = 1_000, end = 1_499, result = FileJobResult.Done(0))

        assertShown(listOf(state), now = 1_499, ids = emptyList(), change = null)
        assertShown(listOf(state), now = 1_600, ids = emptyList(), change = null)
        assertTrue(state.isOver(1_499))
    }

    @Test
    fun doneRightAtDelay_shownForSecond() {
        val states = listOf(state(1, start = 1_000, end = 1_500, result = FileJobResult.Done(0)))

        assertShown(states, now = 1_500, ids = listOf(1), change = 2_500)
        assertShown(states, now = 2_499, ids = listOf(1), change = 2_500)
        assertShown(states, now = 2_500, ids = emptyList(), change = null)
    }

    @Test
    fun longDone_leavesAfterSecond() {
        val state = state(1, start = 1_000, end = 60_000, result = FileJobResult.Done(0))

        assertFalse(state.isOver(60_999))
        assertTrue(state.isOver(61_000))
        assertShown(listOf(state), now = 60_100, ids = listOf(1), change = 61_000)
    }

    @Test
    fun skipped_shownAtOnceAndKept() {
        val states = listOf(state(1, start = 1_000, end = 1_100, result = FileJobResult.Done(3)))

        assertShown(states, now = 1_100, ids = listOf(1), change = null)
        assertShown(states, now = 1_000_000, ids = listOf(1), change = null)
    }

    @Test
    fun failed_shownAtOnceAndKept() {
        val states = listOf(state(1, start = 1_000, end = 1_010, result = FileJobResult.Failed))

        assertShown(states, now = 1_010, ids = listOf(1), change = null)
        assertShown(states, now = 1_000_000, ids = listOf(1), change = null)
    }

    @Test
    fun order_byAppearance() {
        val running = state(1, start = 1_000)
        val failed = state(2, start = 1_100, end = 1_200, result = FileJobResult.Failed)
        val states = listOf(running, failed)

        assertShown(states, now = 1_300, ids = listOf(2), change = 1_500)
        assertShown(states, now = 1_500, ids = listOf(2, 1), change = null)
    }

    @Test
    fun failedAfterAppearance_keepsPlace() {
        val first = state(1, start = 1_000)
        val second = state(2, start = 1_200)
        assertShown(listOf(first, second), now = 2_000, ids = listOf(1, 2), change = null)

        val failed = state(1, start = 1_000, end = 5_000, result = FileJobResult.Failed)
        assertShown(listOf(failed, second), now = 5_000, ids = listOf(1, 2), change = null)
    }

    @Test
    fun change_isNearest() {
        val states = listOf(
            state(1, start = 0, end = 5_000, result = FileJobResult.Done(0)), // уйдёт в 6000
            state(2, start = 5_200), // появится в 5700
            state(3, start = 0),
        )

        assertShown(states, now = 5_300, ids = listOf(1, 3), change = 5_700)
        assertShown(states, now = 5_700, ids = listOf(1, 3, 2), change = 6_000)
        assertShown(states, now = 6_000, ids = listOf(3, 2), change = null)
    }

    @Test
    fun repeatedBeforeShown_silent() {
        val state = state(1, start = 1_000)

        assertEquals(0L, state.repeatedAt(1_499).progress.repeatMillis)
        assertShown(listOf(state.repeatedAt(1_499)), now = 1_499, ids = emptyList(), change = 1_500) // не раньше времени
    }

    @Test
    fun repeatedAfterShown_answers() {
        assertEquals(1_500L, state(1, start = 1_000).repeatedAt(1_500).progress.repeatMillis)
    }

    // Строка открытия видна раньше, но второй тап двойного — всё равно молча
    @Test
    fun openingRepeatedAtOnce_silent() {
        val opening = state(1, start = 1_000, showDelay = OPEN_SHOW_DELAY_MILLIS)

        assertEquals(0L, opening.repeatedAt(1_300).progress.repeatMillis)
        assertEquals(1_500L, opening.repeatedAt(1_500).progress.repeatMillis)
    }

    private fun assertShown(states: List<FileJobState>, now: Long, ids: List<Int>, change: Long?) {
        val shown = states.shownAt(now)

        assertEquals(ids, shown.progresses.map { it.id })
        assertEquals(change, shown.changeMillis)
    }

    private fun state(
        id: Int,
        start: Long,
        end: Long? = null,
        result: FileJobResult? = null,
        showDelay: Long = JOB_SHOW_DELAY_MILLIS,
    ) =
        FileJobState(
            progress = FileJobProgress(id = id, title = "", fraction = null, text = null, result = result),
            startMillis = start,
            endMillis = end,
            showDelayMillis = showDelay,
        )
}
