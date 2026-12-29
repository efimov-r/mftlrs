/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.navigation

import me.zhanghai.android.files.filelist.linuxPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarkDirectoriesTest {
    private fun bookmark(id: Long, path: String) = BookmarkDirectory(id, null, linuxPath(path))

    private val music = bookmark(1, "/sdcard/Music")
    private val photos = bookmark(2, "/sdcard/DCIM")

    @Test
    fun `папка другой закладки занята`() {
        assertEquals(photos, listOf(music, photos).findOtherByPath(music.id, linuxPath("/sdcard/DCIM")))
    }

    @Test
    fun `своя и свободная папка не заняты`() {
        assertNull(listOf(music, photos).findOtherByPath(music.id, linuxPath("/sdcard/Music")))
        assertNull(listOf(music, photos).findOtherByPath(music.id, linuxPath("/sdcard/Movies")))
    }

    @Test
    fun `дубль, добавленный раньше, можно сохранить с той же папкой`() {
        val duplicate = bookmark(3, "/sdcard/Music")
        assertNull(listOf(music, duplicate).findOtherByPath(duplicate.id, linuxPath("/sdcard/Music")))
    }

    @Test
    fun `закладку перевели на другую папку, а на прежнюю добавили новую — прежняя занята`() {
        val moved = bookmark(music.id, "/sdcard/Movies")
        val added = bookmark(3, "/sdcard/Music")
        assertEquals(added, listOf(moved, added).findOtherByPath(music.id, linuxPath("/sdcard/Music")))
    }

    @Test
    fun `закладку удалили и добавили на ту же папку новую — папка занята`() {
        val added = bookmark(3, "/sdcard/Music")
        assertEquals(added, listOf(added).findOtherByPath(music.id, linuxPath("/sdcard/Music")))
    }
}
