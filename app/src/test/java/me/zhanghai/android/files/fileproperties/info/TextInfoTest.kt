/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextInfoTest {
    @Test
    fun utf8LinesWordsCharacters() {
        val stats = textStats("Привет, мир\nвторая строка 😀".toByteArray().inputStream())
        assertEquals(TextEncoding.UTF8, stats.encoding)
        assertEquals(2L, stats.lines)
        assertEquals(5L, stats.words)
        assertEquals(27L, stats.characters) // смайл — одна кодовая точка
        assertEquals(LineEndings.LF, stats.lineEndings)
    }

    @Test
    fun crlfAndMixed() {
        assertEquals(LineEndings.CRLF, textStats("a\r\nb\r\n".byteInputStream()).lineEndings)
        assertEquals(2L, textStats("a\r\nb\r\n".byteInputStream()).lines)
        assertEquals(LineEndings.MIXED, textStats("a\nb\r\nc".byteInputStream()).lineEndings)
        assertEquals(LineEndings.CR, textStats("a\rb".byteInputStream()).lineEndings)
        assertNull(textStats("one line".byteInputStream()).lineEndings)
    }

    @Test
    fun bomAndInvalidUtf8() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "ab".toByteArray()
        assertEquals(TextEncoding.UTF8_BOM, textStats(bom.inputStream()).encoding)
        assertEquals(2L, textStats(bom.inputStream()).characters)
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "ab".toByteArray(Charsets.UTF_16LE)
        assertEquals(TextEncoding.UTF16_LE, textStats(utf16.inputStream()).encoding)
        assertEquals(2L, textStats(utf16.inputStream()).characters)
        val windows1251 = "Привет".toByteArray(charset("windows-1251"))
        assertEquals(TextEncoding.NOT_UTF8, textStats(windows1251.inputStream()).encoding)
    }
}
