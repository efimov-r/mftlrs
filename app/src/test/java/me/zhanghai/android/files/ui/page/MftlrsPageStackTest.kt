/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.os.Parcel
import androidx.compose.runtime.Composable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MftlrsPageStackTest {
    @Test
    fun new_isClosed() {
        val stack = MftlrsPageStack("test")

        assertFalse(stack.isOpen)
        assertNull(stack.top)
    }

    @Test
    fun reset_opensWithOnePage() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        stack.open(TestPage("b"))

        stack.reset(TestPage("c"))

        assertEquals(listOf(TestPage("c")), stack.entries.value.map { it.page })
    }

    @Test
    fun open_addsOnTopWithGrowingId() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        val first = stack.top!!

        stack.open(TestPage("b"))

        assertEquals(TestPage("b"), stack.top!!.page)
        assertTrue(stack.top!!.id > first.id) // вперёд — по росту id
    }

    @Test
    fun samePageTwice_differentEntries() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))

        stack.open(TestPage("a"))

        val (bottom, top) = stack.entries.value
        assertEquals(bottom.page, top.page)
        assertNotEquals(bottom.id, top.id)
    }

    @Test
    fun back_removesTop_onFirstCloses() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        stack.open(TestPage("b"))

        stack.back()
        assertEquals(TestPage("a"), stack.top!!.page)

        stack.back()
        assertFalse(stack.isOpen)
    }

    @Test
    fun close_removesAll() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        stack.open(TestPage("b"))

        stack.close()

        assertFalse(stack.isOpen)
    }

    @Test
    fun backToRoot_keepsFirstEntry() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        val root = stack.top!!
        stack.open(TestPage("b"))
        stack.open(TestPage("c"))

        stack.backToRoot()

        assertEquals(listOf(root), stack.entries.value) // та же запись: состояние корня на месте
    }

    @Test
    fun backToRoot_onClosedStaysClosed() {
        val stack = MftlrsPageStack("test")

        stack.backToRoot()

        assertFalse(stack.isOpen)
    }

    @Test
    fun backPast_removesPageAndAbove() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        val root = stack.top!!
        stack.open(TestPage("add"))
        stack.open(TestPage("form"))

        assertTrue(stack.backPast(TestPage("add")))

        assertEquals(listOf(root), stack.entries.value)
    }

    @Test
    fun backPast_takesLastSamePage() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        stack.open(TestPage("b"))
        stack.open(TestPage("a"))
        stack.open(TestPage("c"))

        stack.backPast(TestPage("a"))

        assertEquals(listOf(TestPage("a"), TestPage("b")), stack.entries.value.map { it.page })
    }

    @Test
    fun backPast_missingPageKeepsStack() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        stack.open(TestPage("b"))

        assertFalse(stack.backPast(TestPage("x")))

        assertEquals(listOf(TestPage("a"), TestPage("b")), stack.entries.value.map { it.page })
    }

    @Test
    fun putResultBelow_goesToOpener() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        val opener = stack.top!!
        stack.open(TestPage("b"))
        val child = stack.top!!

        stack.putResultBelow(child.id, "UTF-8")
        stack.back()

        assertEquals("UTF-8", stack.takeResult(opener.id))
        assertNull(stack.takeResult(opener.id)) // один раз
    }

    @Test
    fun putResultBelow_onFirstIgnored() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))

        stack.putResultBelow(stack.top!!.id, "x")

        assertTrue(stack.results.value.isEmpty())
    }

    @Test
    fun result_removedWithEntry() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        stack.open(TestPage("b"))
        stack.putResultBelow(stack.top!!.id, "x")

        stack.close()

        assertTrue(stack.results.value.isEmpty())
    }

    @Test
    fun resetAfterClose_newerId() {
        val stack = MftlrsPageStack("test")
        stack.reset(TestPage("a"))
        val old = stack.top!!
        stack.close()

        stack.reset(TestPage("a"))

        assertTrue(stack.top!!.id > old.id) // новое открытие — новая запись: поля и ViewModel заново
    }

    private data class TestPage(val name: String) : MftlrsPage {
        @Composable
        override fun MftlrsPageScope.Content() {}

        override fun describeContents(): Int = 0

        override fun writeToParcel(dest: Parcel, flags: Int) {}
    }
}
