/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive.archiver

import java8.nio.file.Path
import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.PosixFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.util.Locale

class ArchiveContentTest {
    private val archive = "/data/test/names.zip"
    private val cp866 = Charset.forName("IBM866")
    private val cp1251 = Charset.forName("windows-1251")

    @Test
    fun knownCharset_utf8AndTree() {
        val content = content(null, file("Папка/Файл.txt"), directory("Пустая/"), file("a.txt"))
        assertTrue(content.isCharsetKnown)
        val listing = content.listing(Charsets.UTF_8)
        assertEquals(setOf("/", "/Папка", "/Папка/Файл.txt", "/Пустая", "/a.txt"), listing.names())
        assertEquals(setOf("/Папка", "/Пустая", "/a.txt"), listing.children(""))
        assertEquals(setOf("/Папка/Файл.txt"), listing.children("Папка"))
        assertEquals(emptySet<String>(), listing.children("Пустая"))
        assertTrue(listing.entries.getValue(path("Папка")).isDirectory) // своей записи у папки нет
    }

    @Test
    fun unknownCharset_namesInChosen() {
        val content = content(emptySet(), file("Папка/Файл.txt", cp866), file("a.txt"))
        assertFalse(content.isCharsetKnown)
        assertEquals("IBM866", content.autoCharset(listOf(Locale.forLanguageTag("ru"))).name())
        assertEquals(setOf("/", "/Папка", "/Папка/Файл.txt", "/a.txt"), content.listing(cp866).names())
        val entry = content.listing(cp866).entries.getValue(path("Папка/Файл.txt"))
        assertEquals("Папка/Файл.txt".bytes(cp866), entry.rawName)
        assertEquals("Папка/Файл.txt", entry.name)
    }

    // Часть имён с меткой UTF-8: они — UTF-8 при любой выбранной кодировке, остальные — в ней
    @Test
    fun mixedZip_flaggedNamesStayUtf8() {
        val content = content(
            setOf("Привет.txt".bytes(Charsets.UTF_8), "Папка".bytes(Charsets.UTF_8)),
            file("Привет.txt"), directory("Папка/"), file("Сад.txt", cp866),
        )
        assertEquals("IBM866", content.autoCharset(listOf(Locale.forLanguageTag("ru"))).name())
        assertEquals(setOf("/", "/Привет.txt", "/Папка", "/Сад.txt"), content.listing(cp866).names())
        assertTrue("/Привет.txt" in content.listing(cp1251).names())
    }

    // Две буквы каждого имени не читаются как UTF-8 и становятся «��»: раньше из трёх файлов был виден один
    @Test
    fun sameNames_numbered() {
        val content = content(
            emptySet(), file("Да.txt", cp1251), file("Не.txt", cp1251), file("Да.txt", cp1251), file("Ку.txt", cp1251),
        )
        val names = content.listing(Charsets.UTF_8).names()
        assertEquals(setOf("/", "/\uFFFD\uFFFD.txt", "/\uFFFD\uFFFD (1).txt", "/\uFFFD\uFFFD (2).txt"), names)
        val entry = content.listing(Charsets.UTF_8).entries.getValue(path("\uFFFD\uFFFD (2).txt"))
        assertEquals("Ку.txt".bytes(cp1251), entry.rawName)
        assertEquals(3, content.listing(cp1251).names().size - 1)
    }

    // Номер не занимает имя настоящего файла; папки с одинаковыми именами сливаются
    @Test
    fun sameNames_realNameKept() {
        val listing = content(
            emptySet(),
            file("Да.txt", cp1251), file("Не.txt", cp1251), file("\uFFFD\uFFFD (1).txt"),
            file("Да/1.txt", cp1251), file("Не/2.txt", cp1251),
        ).listing(Charsets.UTF_8)
        assertEquals("\uFFFD\uFFFD (1).txt".bytes(Charsets.UTF_8), listing.entries.getValue(path("\uFFFD\uFFFD (1).txt")).rawName)
        assertEquals("Не.txt".bytes(cp1251), listing.entries.getValue(path("\uFFFD\uFFFD (2).txt")).rawName)
        assertEquals(setOf("/\uFFFD\uFFFD/1.txt", "/\uFFFD\uFFFD/2.txt"), listing.children("\uFFFD\uFFFD"))
    }

    // Файл и папка с одним именем: папка — под своим, содержимое не теряется
    @Test
    fun fileAndDirectoryWithSameName_fileNumbered() {
        val listing = content(emptySet(), file("Да", cp1251), file("Не/1.txt", cp1251)).listing(Charsets.UTF_8)
        assertEquals(setOf("/\uFFFD\uFFFD", "/\uFFFD\uFFFD (1)"), listing.children(""))
        assertTrue(listing.entries.getValue(path("\uFFFD\uFFFD")).isDirectory)
        assertEquals(setOf("/\uFFFD\uFFFD/1.txt"), listing.children("\uFFFD\uFFFD"))
    }

    @Test
    fun parentDirectoryNames_stayInside() {
        val names = content(null, file("../../out.txt"), file("a/../../b.txt"), file("a/.."), directory("/"))
            .listing(Charsets.UTF_8).names()
        assertEquals(setOf("/", "/out.txt", "/b.txt"), names)
    }

    @Test
    fun translatePath_directoryAndFile() {
        val content = content(
            emptySet(), file("Фото/Море/1.jpg", cp866), file("Да.txt", cp1251), file("Не.txt", cp1251), file("ascii/a.txt"),
        )
        val garbled = content.listing(cp1251).paths[0]!!
        assertEquals(path("Фото/Море"), content.translatePath(garbled.parent, cp1251, cp866))
        assertEquals(path("Фото/Море/1.jpg"), content.translatePath(garbled, cp1251, cp866))
        assertEquals(garbled, content.translatePath(path("Фото/Море/1.jpg"), cp866, cp1251))
        assertEquals(path("ascii"), content.translatePath(path("ascii"), cp1251, cp866))
        assertEquals(path(""), content.translatePath(path(""), cp1251, cp866))
        assertEquals(path("Не.txt"), content.translatePath(path("\uFFFD\uFFFD (1).txt"), Charsets.UTF_8, cp1251))
        assertNull(content.translatePath(path("нет такой"), cp1251, cp866))
    }

    // Сначала — из папки на экране, длинные раньше коротких, без повторов
    @Test
    fun sampleNames() {
        val content = content(
            emptySet(),
            directory("Фотографии/", cp866), file("Фотографии/Я.jpg", cp866), file("Фотографии/Закат.jpg", cp866),
            file("Документы/1.txt", cp866), file("Документы/2.txt", cp866), file("a.txt"),
        )
        fun sample(directory: String, count: Int) =
            content.sampleNames(path(directory), cp866, count).map { it.toString(cp866) }
        assertEquals(listOf("Закат.jpg", "Я.jpg"), sample("Фотографии", 2))
        assertEquals("Фотографии", sample("", 1).single())
        assertEquals(listOf("Фотографии", "Документы", "Закат.jpg", "Я.jpg"), sample("", 9))
    }

    @Test
    fun retainListings_madeAgain() {
        val content = content(emptySet(), file("Файл.txt", cp866))
        val listing = content.listing(cp866)
        content.retainListings(listOf(cp1251))
        assertEquals(listing.names(), content.listing(cp866).names())
    }

    private fun content(utf8Names: Set<ByteString>?, vararg entries: ReadArchive.RawEntry) =
        ArchiveContent(path(""), entries.toList(), utf8Names)

    private fun path(entry: String): Path = archivePath(archive, entry)

    private fun ArchiveListing.names(): Set<String> = entries.keys.mapTo(mutableSetOf()) { it.toString() }

    private fun ArchiveListing.children(directory: String): Set<String> =
        tree.getValue(path(directory)).mapTo(mutableSetOf()) { it.toString() }

    private fun file(name: String, charset: Charset = Charsets.UTF_8) = entry(name, charset, PosixFileType.REGULAR_FILE)

    private fun directory(name: String, charset: Charset = Charsets.UTF_8) = entry(name, charset, PosixFileType.DIRECTORY)

    private fun entry(name: String, charset: Charset, type: PosixFileType) =
        ReadArchive.RawEntry(name.bytes(charset), false, null, null, null, type, 0, 0, null, 0, null, emptySet(), null)
}
