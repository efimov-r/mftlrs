/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.filelist.directory
import me.zhanghai.android.files.filelist.file
import me.zhanghai.android.files.filelist.link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TIME = 1_766_000_000_000L

class FileJobConflictTest {
    @Test
    fun differentTime_newerMarked() {
        assertEquals(true, isSourceNewer(TIME + 60_000, TIME))
        assertEquals(false, isSourceNewer(TIME, TIME + 60_000))
    }

    // FAT и ZIP хранят время с точностью до 2 секунд: копия того же файла — не новее и не старее
    @Test
    fun roundedTime_same() {
        assertNull(isSourceNewer(TIME, TIME))
        assertNull(isSourceNewer(TIME + 2_000, TIME))
        assertNull(isSourceNewer(TIME, TIME + 1_999))
        assertEquals(true, isSourceNewer(TIME + 2_001, TIME))
    }

    @Test
    fun noTime_nothingMarked() {
        assertNull(isSourceNewer(0, TIME))
        assertNull(isSourceNewer(TIME, 0))
        assertNull(isSourceNewer(-1, TIME))
    }

    @Test
    fun folderOnFolder_merged() {
        val question = question(directory("/src/a"), directory("/dst/a"))
        assertTrue(question.isMerge)
        assertTrue(question.canMergeOrReplace)
    }

    @Test
    fun targetFile_replaced() {
        for (source in listOf(file("/src/a"), directory("/src/a"))) {
            val question = question(source, file("/dst/a"))
            assertFalse(question.isMerge)
            assertTrue(question.canMergeOrReplace)
        }
    }

    // Папку файлом не заменяем; ссылка на папку — не папка, заменяется сама ссылка
    @Test
    fun fileOnFolder_onlyRenameOrSkip() {
        val question = question(file("/src/a"), directory("/dst/a"))
        assertFalse(question.isMerge)
        assertFalse(question.canMergeOrReplace)
        assertTrue(question(file("/src/a"), link("/dst/a", "b", isTargetDirectory = true)).canMergeOrReplace)
    }

    private fun question(source: FileItem, target: FileItem): FileJobConflictQuestion =
        FileJobConflictQuestion(source, target, CopyMoveType.COPY, canApplyToAll = false)
}
