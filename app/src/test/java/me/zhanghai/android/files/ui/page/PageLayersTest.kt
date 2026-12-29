/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.os.Parcel
import androidx.compose.runtime.Composable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLayersTest {
    private val full = TestPage("full", MftlrsPageHeight.FULL)
    private val form = TestPage("form", MftlrsPageHeight.CONTENT)
    private val question = TestPage("question", MftlrsPageHeight.CONTENT, isCentered = true)

    @Test
    fun closed_bothEmpty() {
        val layers = pageLayers(emptyList(), isWide = false)

        assertLayers(layers, sheet = emptyList(), window = emptyList())
        assertNull(layers.sheetTopId)
        assertNull(layers.windowTopId)
    }

    @Test
    fun wide_allInWindow() {
        val layers = pageLayers(entries(full, form, question), isWide = true)

        assertLayers(layers, sheet = emptyList(), window = listOf(full, form, question))
        assertEquals(2L, layers.windowTopId)
    }

    @Test
    fun narrow_sheetPages() {
        val layers = pageLayers(entries(full, form), isWide = false)

        assertLayers(layers, sheet = listOf(full, form), window = emptyList())
        assertEquals(1L, layers.sheetTopId)
    }

    @Test
    fun narrow_questionAlone() {
        val layers = pageLayers(entries(question), isWide = false)

        assertLayers(layers, sheet = emptyList(), window = listOf(question))
        assertFalse(layers.isSheetHidden)
        assertEquals(0L, layers.windowTopId)
    }

    @Test
    fun narrow_questionOverFullPage_pageStaysCovered() {
        val layers = pageLayers(entries(form, full, question), isWide = false)

        assertLayers(layers, sheet = listOf(form, full), window = listOf(question))
        assertFalse(layers.isSheetHidden)
        assertNull(layers.sheetTopId) // нажатий под вопросом нет
        assertEquals(2L, layers.windowTopId)
    }

    @Test
    fun narrow_questionOverForm_formHidden() {
        val layers = pageLayers(entries(full, form, question), isWide = false)

        assertLayers(layers, sheet = listOf(full, form), window = listOf(question))
        assertTrue(layers.isSheetHidden)
        assertNull(layers.sheetTopId)
    }

    @Test
    fun narrow_twoQuestions_oneDialog() {
        val other = TestPage("other", MftlrsPageHeight.CONTENT, isCentered = true)
        val layers = pageLayers(entries(full, question, other), isWide = false)

        assertLayers(layers, sheet = listOf(full), window = listOf(question, other))
    }

    @Test
    fun narrow_sheetOverQuestion_inSheet() {
        val layers = pageLayers(entries(question, form), isWide = false)

        assertLayers(layers, sheet = listOf(question, form), window = emptyList())
        assertEquals(1L, layers.sheetTopId)
    }

    @Test
    fun fullScreen_wide_pagesOnScreen() {
        val layers = pageLayers(entries(full, form), isWide = true, isFullScreen = true)

        assertLayers(layers, sheet = listOf(full, form), window = emptyList())
        assertEquals(1L, layers.sheetTopId)
    }

    @Test
    fun fullScreen_questionOverForm_formStays() {
        val layers = pageLayers(entries(full, form, question), isWide = false, isFullScreen = true)

        assertLayers(layers, sheet = listOf(full, form), window = listOf(question))
        assertFalse(layers.isSheetHidden)
        assertNull(layers.sheetTopId)
    }

    private fun entries(vararg pages: TestPage): List<MftlrsPageEntry> =
        pages.mapIndexed { index, page -> MftlrsPageEntry(index.toLong(), page) }

    private fun assertLayers(layers: PageLayers, sheet: List<TestPage>, window: List<TestPage>) {
        assertEquals(sheet, layers.sheet.map { it.page })
        assertEquals(window, layers.window.map { it.page })
    }

    private data class TestPage(
        val name: String,
        val pageHeight: MftlrsPageHeight,
        override val isCentered: Boolean = false,
    ) : MftlrsPage {
        override fun height(isWide: Boolean): MftlrsPageHeight = pageHeight

        @Composable
        override fun MftlrsPageScope.Content() {}

        override fun describeContents(): Int = 0

        override fun writeToParcel(dest: Parcel, flags: Int) {}
    }
}
