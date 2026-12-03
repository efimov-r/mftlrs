/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.fileproperties.image.parsePsdHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

// Двоичные форматы: ZIP, шрифты, торрент, SQLite, ELF, PSD
class BinaryFormatInfoTest {
    @Test
    fun zipCommentAndComicPages() {
        val comment = "Hello".toByteArray()
        val eocd = byteArrayOf(0x50, 0x4B, 0x05, 0x06) + ByteArray(16) + byteArrayOf(comment.size.toByte(), 0)
        assertEquals("Hello", zipComment(ByteArray(10) + eocd + comment))
        assertNull(zipComment(ByteArray(30)))
        assertTrue(isImageName("pages/001.JPG"))
    }

    @Test
    fun archiveDirectoriesFromFilePaths() {
        val directories = ArchiveDirectories()
        directories.addFile("a/b/c.txt") // папки a и a/b без своих записей
        directories.addDirectory("a/b/")
        directories.addDirectory("./d/")
        directories.addFile("./e.txt")
        directories.addFile("root.txt")
        assertEquals(3, directories.count)
    }

    @Test
    fun fontNameMaxpAndAxes() {
        val license = "This Font Software is licensed under the SIL Open Font License, Version 1.1. ".repeat(20) // длиннее 500
        val name = nameTable(
            1 to "Inter",
            2 to "Regular",
            5 to "Version 4.0",
            9 to "Rasmus",
            13 to license,
            14 to "https://openfontlicense.org",
        )
        val maxp = byteArrayOf(0, 1, 0, 0, 0x01, 0x2C) // 300 глифов
        val fvar = ByteArray(16).also {
            it[5] = 16 // смещение осей
            it[9] = 2 // осей
            it[11] = 20 // размер записи
        } + "wght".toByteArray() + ByteArray(16) + "opsz".toByteArray() + ByteArray(16)
        val font = sfnt(mapOf("fvar" to fvar, "maxp" to maxp, "name" to name))
        val metadata = readFontMetadata { offset, length ->
            font.copyOfRange(offset.toInt().coerceAtMost(font.size), (offset + length).toInt().coerceAtMost(font.size))
        }!!
        assertEquals("TrueType", metadata.format)
        assertEquals("Inter", metadata.family)
        assertEquals("Regular", metadata.style)
        assertEquals("4.0", metadata.version)
        assertEquals("Rasmus", metadata.designer)
        assertEquals(license.trim(), metadata.license) // целиком: на экране обрезается по строкам, копируется весь
        assertEquals("https://openfontlicense.org", metadata.licenseUrl)
        assertEquals(300, metadata.glyphs)
        assertEquals(listOf("wght", "opsz"), metadata.axes)
    }

    @Test
    fun torrentSingleFile() {
        val info = "d6:lengthi1048576e4:name8:file.iso12:piece lengthi262144e6:pieces20:${"x".repeat(20)}7:privatei1ee"
        val torrent = "d8:announce19:udp://tracker.one:813:announce-listll19:udp://tracker.one:8el19:udp://tracker.two:8ee" +
            "10:created by6:mktorr4:info${info}e"
        val metadata = parseTorrent(torrent.toByteArray(Charsets.ISO_8859_1))!!
        assertEquals("file.iso", metadata.name)
        assertEquals(1048576L, metadata.size)
        assertEquals(1, metadata.fileCount)
        assertEquals(262144L, metadata.pieceLength)
        assertEquals(listOf("udp://tracker.one:8", "udp://tracker.two:8"), metadata.trackers)
        assertTrue(metadata.isPrivate)
        assertEquals("mktorr", metadata.createdBy)
        val expectedHash = MessageDigest.getInstance("SHA-1").digest(info.toByteArray(Charsets.ISO_8859_1))
            .joinToString("") { "%02X".format(it) }
        assertEquals(expectedHash, metadata.infoHashV1?.uppercase())
        assertTrue(metadata.magnet!!.startsWith("magnet:?xt=urn:btih:"))
    }

    @Test
    fun torrentV2FileTree() {
        val tree = "d5:a.txtd0:d6:lengthi10eee3:dird5:b.txtd0:d6:lengthi5eeeee"
        val torrent = "d4:infod9:file treed${tree.removePrefix("d")}12:meta versioni2e4:name3:dir12:piece lengthi16384eee"
        val metadata = parseTorrent(torrent.toByteArray())!!
        assertEquals(15L, metadata.size)
        assertEquals(2, metadata.fileCount)
        assertNull(metadata.infoHashV1)
        assertEquals(64, metadata.infoHashV2?.length)
    }

    @Test
    fun sqliteHeader() {
        val header = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(84)
        header[16] = 0x10 // 4096
        header[59] = 1 // UTF-8
        header[63] = 7 // user_version
        val parsed = parseSqliteHeader(header)!!
        assertEquals(4096L, parsed.pageSize)
        assertEquals(1, parsed.textEncoding)
        assertEquals(7L, parsed.userVersion)
        assertNull(parseSqliteHeader(ByteArray(100)))
    }

    @Test
    fun elfLibraryAndProgram() {
        val library = elf64(type = 3, machine = 0xB7, interpreter = false)
        val program = elf64(type = 3, machine = 0x3E, interpreter = true)
        fun read(bytes: ByteArray) = { offset: Long, length: Int ->
            bytes.copyOfRange(offset.toInt().coerceAtMost(bytes.size), (offset + length).toInt().coerceAtMost(bytes.size))
        }
        val libraryHeader = readElf(read(library))!!
        assertEquals(64, libraryHeader.bits)
        assertEquals("ARM64", libraryHeader.architecture)
        assertEquals(R.string.file_properties_info_library, libraryHeader.type)
        assertEquals(R.string.file_properties_info_program, readElf(read(program))!!.type)
        assertNull(readElf(read(ByteArray(64))))
    }

    @Test
    fun psdHeader() {
        val header = "8BPS".toByteArray() + byteArrayOf(0, 1) + ByteArray(6) + byteArrayOf(0, 3) +
            byteArrayOf(0, 0, 0x02, 0x00) + byteArrayOf(0, 0, 0x03, 0x00) + byteArrayOf(0, 8, 0, 3)
        val psd = parsePsdHeader(header)!!
        assertEquals(768, psd.width)
        assertEquals(512, psd.height)
        assertEquals(3, psd.channels)
        assertEquals(8, psd.depth)
        assertEquals(3, psd.colorMode)
    }

    // Таблица name: формат 0, записи Windows, английский (США), строки UTF-16BE
    private fun nameTable(vararg names: Pair<Int, String>): ByteArray {
        val strings = names.map { it.second.toByteArray(Charsets.UTF_16BE) }
        val output = ByteArrayOutputStream()
        output.write(u16(0) + u16(names.size) + u16(6 + names.size * 12))
        var offset = 0
        names.forEachIndexed { index, (nameId, _) ->
            output.write(u16(3) + u16(1) + u16(0x409) + u16(nameId) + u16(strings[index].size) + u16(offset))
            offset += strings[index].size
        }
        strings.forEach { output.write(it) }
        return output.toByteArray()
    }

    private fun sfnt(tables: Map<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(byteArrayOf(0, 1, 0, 0) + u16(tables.size) + ByteArray(6))
        var offset = 12 + tables.size * 16
        for ((tag, data) in tables) {
            output.write(tag.toByteArray() + ByteArray(4) + u32(offset) + u32(data.size))
            offset += data.size
        }
        tables.values.forEach { output.write(it) }
        return output.toByteArray()
    }

    // ELF64, little-endian; заголовок программы PT_INTERP или PT_LOAD
    private fun elf64(type: Int, machine: Int, interpreter: Boolean): ByteArray {
        val header = ByteArray(64)
        header[0] = 0x7F
        "ELF".toByteArray().copyInto(header, 1)
        header[4] = 2
        header[5] = 1
        header[16] = type.toByte()
        header[18] = (machine and 0xFF).toByte()
        header[19] = (machine shr 8).toByte()
        header[32] = 64 // e_phoff
        header[54] = 56 // e_phentsize
        header[56] = 1 // e_phnum
        val programHeader = ByteArray(56)
        programHeader[0] = if (interpreter) 3 else 1
        return header + programHeader
    }

    private fun u16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())

    private fun u32(value: Int) = byteArrayOf((value shr 24).toByte(), (value shr 16).toByte(), (value shr 8).toByte(), value.toByte())
}
