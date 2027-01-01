/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class TextFileEncodingTest {
    private val windows1251 = Charset.forName("windows-1251")
    private val cp866 = Charset.forName("IBM866")

    @Test
    fun utf8_readAsIs() {
        val decoded = decodeText("Привет 😀\r\n".toByteArray(), chosen = null)

        assertEquals("Привет 😀\r\n", decoded.text)
        assertEquals(TextReading(), decoded.reading)
        assertFalse(decoded.reading.needsEncoding)
    }

    @Test
    fun empty_isUtf8() {
        val decoded = decodeText(ByteArray(0), chosen = null)

        assertEquals("", decoded.text)
        assertEquals(TextReading(), decoded.reading)
    }

    // Знак «�» в самом файле — не испорченный байт
    @Test
    fun replacementCharacterInFile_isNotBadByte() {
        assertFalse(decodeText("a�b".toByteArray(), chosen = null).reading.hasBadBytes)
    }

    @Test
    fun bom_notInText_butWrittenBack() {
        val charsets = listOf(
            Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE, Charsets.UTF_32LE, Charsets.UTF_32BE
        )
        for (charset in charsets) {
            val bytes = "\uFEFFПривет".toByteArray(charset)
            val decoded = decodeText(bytes, chosen = null)

            assertEquals("Привет", decoded.text)
            assertEquals(TextFileEncoding(charset, hasBom = true), decoded.reading.encoding)
            assertFalse(decoded.reading.needsEncoding)
            assertArrayEquals(bytes, encodeText(decoded.text, decoded.reading.encoding))
        }
    }

    @Test
    fun notUtf8_needsEncoding_untilChosen() {
        val bytes = "Привет".toByteArray(windows1251)
        assertTrue(decodeText(bytes, chosen = null).reading.needsEncoding)

        val decoded = decodeText(bytes, chosen = windows1251)
        assertEquals("Привет", decoded.text)
        assertFalse(decoded.reading.needsEncoding)
        assertFalse(decoded.reading.hasBadBytes)
        assertArrayEquals(bytes, encodeText(decoded.text, decoded.reading.encoding))
    }

    // Один испорченный байт: UTF-8 можно выбрать самому, но перед записью об этом спросят
    @Test
    fun brokenUtf8_chosenByHand_editableWithBadBytes() {
        val bytes = "Привет".toByteArray() + 0xFF.toByte()
        assertTrue(decodeText(bytes, chosen = null).reading.needsEncoding)

        val reading = decodeText(bytes, chosen = Charsets.UTF_8).reading
        assertFalse(reading.needsEncoding)
        assertTrue(reading.hasBadBytes)
    }

    // Выбрана «UTF-16» или «UTF-32» без порядка байтов: он — по метке, и лишней метки при записи не появляется
    @Test
    fun utf16AndUtf32_byteOrderFromBom() {
        val charsets = listOf(
            Triple(Charsets.UTF_16, Charsets.UTF_16LE, Charsets.UTF_16BE),
            Triple(Charsets.UTF_32, Charsets.UTF_32LE, Charsets.UTF_32BE),
        )
        for ((chosen, littleEndian, bigEndian) in charsets) {
            val withBom = "\uFEFFПривет".toByteArray(littleEndian)
            val decoded = decodeText(withBom, chosen)
            assertEquals("Привет", decoded.text)
            assertArrayEquals(withBom, encodeText(decoded.text, decoded.reading.encoding))

            val withoutBom = "Привет".toByteArray(bigEndian)
            val decodedWithoutBom = decodeText(withoutBom, chosen)
            assertEquals("Привет", decodedWithoutBom.text)
            assertArrayEquals(withoutBom, encodeText(decodedWithoutBom.text, decodedWithoutBom.reading.encoding))
        }
    }

    // Метка UTF-8 — не метка выбранной кодировки: для неё это просто байты
    @Test
    fun bomOfOtherEncoding_staysInText() {
        val bytes = "\uFEFFabc".toByteArray()
        val decoded = decodeText(bytes, chosen = windows1251)

        assertEquals("п»їabc", decoded.text)
        assertArrayEquals(bytes, encodeText(decoded.text, decoded.reading.encoding))
    }

    @Test
    fun changedTo_sameEncodingKeepsBom_utf16AndUtf32GetIt() {
        val utf8WithBom = TextFileEncoding(Charsets.UTF_8, hasBom = true)
        assertEquals(utf8WithBom, utf8WithBom.changedTo(Charsets.UTF_8))
        assertEquals(TextFileEncoding(windows1251), utf8WithBom.changedTo(windows1251))

        val withoutBom = TextFileEncoding(windows1251)
        assertEquals(TextFileEncoding(Charsets.UTF_8), withoutBom.changedTo(Charsets.UTF_8))
        assertEquals(TextFileEncoding(Charsets.UTF_16LE, hasBom = true), withoutBom.changedTo(Charsets.UTF_16LE))
        assertEquals(TextFileEncoding(Charsets.UTF_16BE, hasBom = true), withoutBom.changedTo(Charsets.UTF_16))
        assertEquals(TextFileEncoding(Charsets.UTF_32LE, hasBom = true), withoutBom.changedTo(Charsets.UTF_32LE))
        assertEquals(TextFileEncoding(Charsets.UTF_32BE, hasBom = true), withoutBom.changedTo(Charsets.UTF_32))
        val utf16WithoutBom = TextFileEncoding(Charsets.UTF_16LE)
        assertEquals(utf16WithoutBom, utf16WithoutBom.changedTo(Charsets.UTF_16LE))
    }

    @Test
    fun missingCharacters_onceInOrder() {
        assertEquals(listOf("😀", "ü"), missingCharacters("Привет 😀, ü 😀\n", windows1251))
        assertEquals(emptyList<String>(), missingCharacters("Привет, №1 «да»\n", windows1251))
        assertEquals(listOf("«", "»"), missingCharacters("№1 «да»", cp866))
        assertEquals(emptyList<String>(), missingCharacters("Привет 😀", Charsets.UTF_8))
        assertEquals(emptyList<String>(), missingCharacters("a�b", windows1251))
    }

    @Test
    fun sample_firstLineWithLetters() {
        val sample = EncodingSample("# config\n\n  имя = Море\nдальше\n".toByteArray(windows1251))

        assertEquals("имя = Море", sample.decode(windows1251))
        assertFalse("Море" in sample.decode(cp866))
    }

    @Test
    fun sample_utf16_alignedToCharacters() {
        for (charset in listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            val text = "a\nПривет, мир\nещё"
            assertEquals("a", EncodingSample(text.toByteArray(charset)).decode(charset))
            assertEquals("a", EncodingSample("\uFEFF$text".toByteArray(charset)).decode(charset))
            // «№» — 0x2116, «ё» — 0x0451: байтов старше 0x7F нет; у «ÿ» — есть, строка — вторая
            assertEquals("Привет, ÿ", EncodingSample("a\nПривет, ÿ\nещё".toByteArray(charset)).decode(charset))
        }
    }

    @Test
    fun sample_longLine_startsNearLetters() {
        val sample = EncodingSample(("a".repeat(500) + "Море" + "b".repeat(500)).toByteArray(windows1251))

        assertEquals("a".repeat(20) + "Море" + "b".repeat(56), sample.decode(windows1251))
    }

    @Test
    fun sample_asciiAndEmpty() {
        assertEquals("first line", EncodingSample("\n\nfirst\tline\nsecond".toByteArray()).decode(windows1251))
        assertEquals("", EncodingSample(ByteArray(0)).decode(Charsets.UTF_16LE))
        assertEquals("", EncodingSample("\n\n".toByteArray()).decode(windows1251))
    }
}
