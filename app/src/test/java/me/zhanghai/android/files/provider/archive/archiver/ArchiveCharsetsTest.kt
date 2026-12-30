/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive.archiver

import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.moveToByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.util.Locale

class ArchiveCharsetsTest {
    private val russianNames = listOf("Документы/Отчёт за год.docx", "Фото/Море.jpg", "readme.txt")

    @Test
    fun auto_dosOrWindowsByLetters() {
        assertEquals("IBM866", auto("ru", russianNames, "IBM866"))
        assertEquals("windows-1251", auto("ru", russianNames, "windows-1251"))
        assertEquals("windows-1251", auto("uk", listOf("Звіт про їжу", "Євген"), "windows-1251"))
        assertEquals("IBM737", auto("el", listOf("Έγγραφα", "Φωτογραφίες"), "IBM737"))
        assertEquals("windows-1253", auto("el", listOf("Έγγραφα", "Φωτογραφίες"), "windows-1253"))
        assertEquals("IBM852", auto("pl", listOf("Zdjęcia ślubne", "Książki"), "IBM852"))
        assertEquals("windows-1250", auto("pl", listOf("Zdjęcia ślubne", "Książki"), "windows-1250"))
        assertEquals("IBM850", auto("de", listOf("Grüße", "Straße", "Überweisung"), "IBM850"))
        assertEquals("windows-1252", auto("de", listOf("Grüße", "Straße", "Überweisung"), "windows-1252"))
    }

    @Test
    fun auto_shortNames() {
        for (name in listOf("сад", "так", "чай", "Ёж", "Ж", "шаг", "мир")) {
            assertEquals(name, "IBM866", auto("ru", listOf(name, "привет"), "IBM866"))
        }
        assertEquals("windows-1251", auto("ru", listOf("Ж", "привет"), "windows-1251"))
    }

    @Test
    fun auto_multibyteOnlyIfAllNamesFit() {
        assertEquals("windows-31j", auto("ja", listOf("書類", "写真.jpg"), "Shift_JIS"))
        assertEquals("GBK", auto("zh-CN", listOf("文件", "照片.jpg"), "GBK"))
        assertEquals("Big5", auto("zh-TW", listOf("文件", "照片.jpg"), "Big5"))
        assertEquals("Big5", auto("zh-Hant-HK", listOf("文件", "照片.jpg"), "Big5"))
        // Японский — первый, но в его кодировке такие имена не читаются — следующий язык
        assertEquals("windows-1251", auto("ja,ru", listOf("Отчёт", "Ы", "Объём"), "windows-1251"))
    }

    // Интерфейс на английском, но телефон знает и русский: латиница — в последнюю очередь
    @Test
    fun auto_firstNonLatinLanguage() {
        assertEquals("IBM866", auto("en-US,ru-RU", russianNames, "IBM866"))
        assertEquals("IBM866", auto("en-US,de-DE,uk-UA", russianNames, "IBM866"))
        assertEquals("IBM437", auto("en-US,de-DE", listOf("café"), "IBM437"))
        assertEquals("IBM850", auto("", listOf("café"), "IBM850"))
        assertEquals("IBM850", auto("hi-IN", listOf("café"), "IBM850"))
    }

    // Одно имя обрезано посреди буквы — остальные не портить
    @Test
    fun auto_almostAllUtf8() {
        val names = (1..9).map { "Отчёт $it".bytes(Charsets.UTF_8) }
        val broken = ByteString.takeBytes("Отчёт".toByteArray().copyOf(5))
        assertEquals("UTF-8", autoArchiveCharset(locales("ru"), names + broken).name())
        assertEquals("IBM866", autoArchiveCharset(locales("ru"), names.take(1) + "Привет".bytes("IBM866")).name())
    }

    @Test
    fun isForFileNames_asciiCompatibleOnly() {
        for (name in listOf("UTF-8", "IBM866", "windows-1251", "KOI8-R", "GBK", "Big5", "Shift_JIS", "EUC-KR")) {
            assertTrue(name, Charset.forName(name).isForFileNames())
        }
        for (name in listOf("UTF-16", "UTF-16LE", "UTF-32", "IBM037", "IBM500")) {
            assertFalse(name, Charset.forName(name).isForFileNames())
        }
        assertNull(charsetOrNull("auto"))
        assertNull(charsetOrNull("нет такой"))
    }

    // В Java на компьютере часть имён — с «x-»
    private fun auto(languages: String, names: List<String>, charset: String): String =
        autoArchiveCharset(locales(languages), names.map { it.bytes(charset) }).name().removePrefix("x-")

    private fun locales(tags: String): List<Locale> = tags.split(',').filter { it.isNotEmpty() }.map(Locale::forLanguageTag)
}

internal fun String.bytes(charset: Charset): ByteString = toByteArray(charset).moveToByteString()

internal fun String.bytes(charset: String): ByteString = bytes(Charset.forName(charset))
