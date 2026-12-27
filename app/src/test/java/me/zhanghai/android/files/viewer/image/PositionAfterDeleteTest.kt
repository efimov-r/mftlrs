/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PositionAfterDeleteTest {
    private val items = listOf("a", "b", "c", "d")

    @Test
    fun shownDeleted_nextTakesItsPlace() {
        assertEquals(1, positionAfterDelete(items, 1, setOf("b")))
        assertEquals(0, positionAfterDelete(items, 0, setOf("a")))
    }

    @Test
    fun lastDeleted_previousShown() {
        assertEquals(2, positionAfterDelete(items, 3, setOf("d")))
        assertEquals(1, positionAfterDelete(items, 3, setOf("c", "d")))
    }

    // Пока удалялось, пролистнули: на экране остаётся та же картинка
    @Test
    fun otherDeleted_sameStaysShown() {
        assertEquals(1, positionAfterDelete(items, 2, setOf("b"))) // «c»
        assertEquals(0, positionAfterDelete(items, 2, setOf("a", "b")))
        assertEquals(1, positionAfterDelete(items, 1, setOf("c"))) // «b»
    }

    @Test
    fun allDeleted_null() {
        assertNull(positionAfterDelete(listOf("a"), 0, setOf("a")))
        assertNull(positionAfterDelete(items, 2, items.toSet()))
    }
}
