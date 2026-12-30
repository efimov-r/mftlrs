/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive.archiver

import me.zhanghai.android.files.fileproperties.info.ByteArrayChannel
import me.zhanghai.android.files.provider.common.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipDirectoryTest {
    @Test
    fun utf8Names_byFlag() {
        val zip = zip(Charsets.UTF_8, "Папка/", "Папка/Файл.txt", "plain.txt")
        assertEquals(names("Папка", "Папка/Файл.txt"), readZipUtf8Names(ByteArrayChannel(zip)))
        assertEquals(emptySet<ByteString>(), readNames(zip(Charset.forName("IBM866"), "Файл.txt")))
    }

    @Test
    fun utf8Names_dataBeforeArchive() {
        val zip = ByteArray(100) { 1 } + zip(Charsets.UTF_8, "Файл.txt")
        assertEquals(names("Файл.txt"), readNames(zip))
    }

    @Test
    fun utf8Names_longCommentAndBrokenFile() {
        val zip = zip(Charsets.UTF_8, "Файл.txt", comment = "x".repeat(60000))
        assertEquals(names("Файл.txt"), readNames(zip))
        assertEquals(emptySet<ByteString>(), readNames(ByteArray(0)))
        assertEquals(emptySet<ByteString>(), readNames(ByteArray(30)))
        assertEquals(emptySet<ByteString>(), readNames(zip.copyOf(zip.size / 2)))
    }

    // Имя в старой кодировке и рядом — в UTF-8 (поле 0x7075); обычное имя с тех пор сменили — поле не в счёт
    @Test
    fun utf8Names_unicodePathField() {
        val name = "Файл.txt".toByteArray(Charset.forName("IBM866"))
        assertEquals(names("Файл.txt"), readNames(directoryWithUnicodePath(name, CRC32().apply { update(name) }.value)))
        assertEquals(emptySet<ByteString>(), readNames(directoryWithUnicodePath(name, 1)))
    }

    // «й» двумя символами (macOS): libarchive отдаёт его одним
    @Test
    fun utf8Names_decomposedLetters() {
        val names = readNames(zip(Charsets.UTF_8, "Ча\u0438\u0306.txt"))
        assertEquals(names("Ча\u0439.txt", "Ча\u0438\u0306.txt"), names)
    }

    @Test
    fun comment() {
        val charset = Charset.forName("IBM866")
        assertEquals("Привет".bytes(charset), zipComment(zip(charset, "a.txt", comment = "Привет")))
        assertNull(zipComment(zip(charset, "a.txt")))
        assertNull(zipComment(ByteArray(30)))
        assertNull(zipComment(ByteArray(3)))
    }

    private fun readNames(bytes: ByteArray): Set<ByteString> = readZipUtf8Names(ByteArrayChannel(bytes))

    private fun names(vararg names: String): Set<ByteString> = names.mapTo(mutableSetOf()) { it.bytes(Charsets.UTF_8) }

    private fun zip(charset: Charset, vararg names: String, comment: String? = null): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output, charset).use { zip ->
            comment?.let { zip.setComment(it) }
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    // Только центральный каталог: одна запись с полем 0x7075 — и конец архива
    private fun directoryWithUnicodePath(name: ByteArray, crc: Long): ByteArray {
        val unicodeName = "Файл.txt".toByteArray()
        val extra = shorts(0x7075, 5 + unicodeName.size) + byteArrayOf(1) + ints(crc) + unicodeName
        val header = ints(0x02014B50) + ByteArray(24) + shorts(name.size, extra.size, 0) + ByteArray(12) + name + extra
        return header + ints(0x06054B50) + shorts(0, 0, 1, 1) + ints(header.size.toLong(), 0) + shorts(0)
    }

    private fun shorts(vararg values: Int): ByteArray =
        values.flatMap { listOf(it.toByte(), (it shr 8).toByte()) }.toByteArray()

    private fun ints(vararg values: Long): ByteArray =
        values.flatMap { value -> (0..3).map { (value shr (it * 8)).toByte() } }.toByteArray()
}
