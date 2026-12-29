/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarkNameTest {
    private fun error(name: String, defaultName: String, vararg otherNames: String): Int? =
        bookmarkNameError(name, defaultName, otherNames.toList())

    @Test
    fun `обычное имя годится, своё и как у папки`() {
        assertNull(error("Фото 2026", "DCIM"))
        assertNull(error("DCIM", "DCIM"))
    }

    @Test
    fun `пустое имя — ошибка, даже если пусто и по умолчанию`() {
        assertEquals(R.string.navigation_bookmark_directory_name_error_empty, error("", "DCIM"))
        assertEquals(R.string.navigation_bookmark_directory_name_error_empty, error("", ""))
    }

    @Test
    fun `косая черта в имени — ошибка`() {
        assertEquals(R.string.navigation_bookmark_directory_name_error_invalid, error("Фото/2026", "DCIM"))
        assertEquals(R.string.navigation_bookmark_directory_name_error_invalid, error("/", "DCIM"))
    }

    @Test
    fun `название сервера с папкой годится и с косой чертой, изменённое — нет`() {
        assertNull(error("nas.local/Photos", "nas.local/Photos"))
        assertEquals(
            R.string.navigation_bookmark_directory_name_error_invalid,
            error("nas.local/Photo", "nas.local/Photos"),
        )
    }

    @Test
    fun `корень без хранилища — имя надо ввести`() {
        assertEquals(R.string.navigation_bookmark_directory_name_error_invalid, error("/", "/"))
    }

    @Test
    fun `имя другой закладки занято, своё и подставленное`() {
        assertEquals(R.string.navigation_bookmark_directory_name_error_exists, error("Фото", "DCIM", "Музыка", "Фото"))
        assertEquals(R.string.navigation_bookmark_directory_name_error_exists, error("DCIM", "DCIM", "DCIM"))
        assertNull(error("Фото 2", "DCIM", "Фото"))
    }

    @Test
    fun `имя как по умолчанию своим не считается`() {
        assertNull(customBookmarkName("DCIM", "DCIM"))
        assertEquals("Фото", customBookmarkName("Фото", "DCIM"))
    }
}
