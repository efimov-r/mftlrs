/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import me.zhanghai.android.files.filejob.WriteFileResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorVersionsTest {
    private val versions = TextEditorVersions().apply { onLoaded() }

    @Test
    fun loaded_nothingToSave() {
        assertState(isChanged = false, isWriting = false, hasUnsaved = false)
    }

    // «*» в заголовке — до конца записи, но вопроса при выходе уже нет: записывается всё
    @Test
    fun saved_unchangedOnlyWhenWritten() {
        versions.onEdited()
        assertState(isChanged = true, isWriting = false, hasUnsaved = true)

        assertTrue(versions.onSave())
        assertState(isChanged = true, isWriting = true, hasUnsaved = false)

        assertFalse(versions.onWritten(WriteFileResult.WRITTEN))
        assertState(isChanged = false, isWriting = false, hasUnsaved = false)
    }

    @Test
    fun editedWhileWriting_staysUnsaved() {
        versions.onEdited()
        versions.onSave()
        versions.onEdited()
        assertState(isChanged = true, isWriting = true, hasUnsaved = true)

        versions.onWritten(WriteFileResult.WRITTEN)
        assertState(isChanged = true, isWriting = false, hasUnsaved = true)
    }

    @Test
    fun savedAgainWhileWriting_writtenNext() {
        versions.onEdited()
        versions.onSave()
        versions.onEdited()

        assertFalse(versions.onSave())
        assertState(isChanged = true, isWriting = true, hasUnsaved = false)

        assertTrue(versions.onWritten(WriteFileResult.WRITTEN))
        assertState(isChanged = true, isWriting = true, hasUnsaved = false)

        assertFalse(versions.onWritten(WriteFileResult.WRITTEN))
        assertState(isChanged = false, isWriting = false, hasUnsaved = false)
    }

    @Test
    fun editedAfterSavedAgain_staysUnsaved() {
        versions.onEdited()
        versions.onSave()
        versions.onEdited()
        versions.onSave()
        versions.onEdited()
        assertState(isChanged = true, isWriting = true, hasUnsaved = true)

        versions.onWritten(WriteFileResult.WRITTEN)
        versions.onWritten(WriteFileResult.WRITTEN)
        assertState(isChanged = true, isWriting = false, hasUnsaved = true)
    }

    // Отложенная запись после неудавшейся не начинается: правки остаются в редакторе
    @Test
    fun writeFails_nextNotStarted() {
        versions.onEdited()
        versions.onSave()
        versions.onEdited()
        versions.onSave()

        assertFalse(versions.onWritten(WriteFileResult.UNCHANGED))
        assertState(isChanged = true, isWriting = false, hasUnsaved = true)
        assertFalse(versions.isFileMaybeBroken)
    }

    // Сохраняли без правок, а запись оборвалась: выйти без вопроса — остаться с половиной файла
    @Test
    fun overwriteBroken_unsavedEvenWithoutEdits() {
        versions.onSave()

        versions.onWritten(WriteFileResult.MAYBE_BROKEN)
        assertState(isChanged = true, isWriting = false, hasUnsaved = true)
        assertTrue(versions.isFileMaybeBroken)

        versions.onSave()
        assertState(isChanged = true, isWriting = true, hasUnsaved = false)
        versions.onWritten(WriteFileResult.UNCHANGED)
        assertTrue(versions.isFileMaybeBroken)

        versions.onSave()
        versions.onWritten(WriteFileResult.WRITTEN)
        assertState(isChanged = false, isWriting = false, hasUnsaved = false)
        assertFalse(versions.isFileMaybeBroken)
    }

    @Test
    fun reloaded_nothingToSave() {
        versions.onEdited()
        versions.onSave()
        versions.onWritten(WriteFileResult.MAYBE_BROKEN)

        versions.onLoaded()
        assertState(isChanged = false, isWriting = false, hasUnsaved = false)
    }

    private fun assertState(isChanged: Boolean, isWriting: Boolean, hasUnsaved: Boolean) {
        assertEquals("isChanged", isChanged, versions.isChanged)
        assertEquals("isWriting", isWriting, versions.isWriting)
        assertEquals("hasUnsaved", hasUnsaved, versions.hasUnsaved)
    }
}
