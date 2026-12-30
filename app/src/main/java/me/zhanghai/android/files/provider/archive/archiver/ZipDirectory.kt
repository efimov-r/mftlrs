/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive.archiver

import java8.nio.channels.SeekableByteChannel
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.moveToByteString
import java.io.IOException
import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.zip.CRC32

// Своё чтение конца ZIP — того, чего libarchive не отдаёт: у каких имён указано, что они в UTF-8, и комментарий

private const val EOCD_SIZE = 22
internal const val ZIP_TAIL_SIZE = 65535 + EOCD_SIZE // длиннее комментарий не бывает

private const val ZIP64_LOCATOR_SIZE = 20
private const val ZIP64_EOCD_SIZE = 56
private const val CENTRAL_HEADER_SIZE = 46

private const val SIGNATURE_CENTRAL_HEADER = 0x02014B50L
private const val SIGNATURE_EOCD = 0x06054B50L
private const val SIGNATURE_ZIP64_LOCATOR = 0x07064B50L
private const val SIGNATURE_ZIP64_EOCD = 0x06064B50L

private const val FLAG_UTF8 = 0x800
private const val EXTRA_UNICODE_PATH = 0x7075

private const val MAX_DIRECTORY_SIZE = 64L * 1024 * 1024

// Запись конца центрального каталога (PK\5\6) в последних байтах файла: её смещение в tail; нет — -1
private fun findZipEnd(tail: ByteArray): Int =
    (tail.size - EOCD_SIZE downTo 0).firstOrNull {
        tail.uint(it) == SIGNATURE_EOCD && it + EOCD_SIZE + tail.ushort(it + 20) <= tail.size
    } ?: -1

// Комментарий ZIP байтами: кодировка в файле не указана. tail — последние ZIP_TAIL_SIZE байт
internal fun zipComment(tail: ByteArray): ByteString? {
    val end = findZipEnd(tail)
    if (end == -1) return null
    val start = end + EOCD_SIZE
    return tail.copyOfRange(start, start + tail.ushort(end + 20)).moveToByteString().takeIf { it.isNotEmpty() }
}

// Имена с меткой UTF-8 (бит 11) и имена из поля Unicode Path — так, как их отдаёт libarchive: без «/» в конце, буквы с
// надстрочными знаками — одним символом (NFC)
@Throws(IOException::class)
internal fun readZipUtf8Names(channel: SeekableByteChannel): Set<ByteString> {
    val directory = readCentralDirectory(channel)
    val decoder = StrictDecoder(Charsets.UTF_8)
    val names = mutableSetOf<ByteString>()
    fun add(name: ByteArray) {
        val bytes = name.moveToByteString()
        if (bytes.isAscii()) return // читается одинаково в любой кодировке
        val string = decoder.decodeOrNull(bytes) ?: return // метка есть, а имя не в UTF-8
        names += Normalizer.normalize(string, Normalizer.Form.NFC).zipNameKey()
        names += string.zipNameKey()
    }

    var offset = 0
    while (offset + CENTRAL_HEADER_SIZE <= directory.size && directory.uint(offset) == SIGNATURE_CENTRAL_HEADER) {
        val nameStart = offset + CENTRAL_HEADER_SIZE
        val extraStart = nameStart + directory.ushort(offset + 28)
        val commentStart = extraStart + directory.ushort(offset + 30)
        if (commentStart > directory.size) break
        val name = directory.copyOfRange(nameStart, extraStart)
        if (directory.ushort(offset + 8) and FLAG_UTF8 != 0) {
            add(name)
        } else {
            findUnicodePath(directory, extraStart, commentStart, name)?.let { add(it) }
        }
        offset = commentStart + directory.ushort(offset + 32)
    }
    return names
}

// Имя для сравнения с readZipUtf8Names()
internal fun ByteString.zipNameKey(): ByteString =
    if (length > 1 && this[lastIndex] == '/'.code.toByte()) substring(0, lastIndex) else this

private fun String.zipNameKey(): ByteString = toByteArray().moveToByteString().zipNameKey()

// Поле Info-ZIP Unicode Path: версия, CRC-32 обычного имени (не сошлась — имя с тех пор сменили), имя в UTF-8
private fun findUnicodePath(bytes: ByteArray, start: Int, end: Int, name: ByteArray): ByteArray? {
    var offset = start
    while (offset + 4 <= end) {
        val fieldStart = offset + 4
        val fieldEnd = fieldStart + bytes.ushort(offset + 2)
        if (fieldEnd > end) return null
        if (bytes.ushort(offset) == EXTRA_UNICODE_PATH && fieldEnd - fieldStart > 5 && bytes[fieldStart] == 1.toByte()) {
            val crc = CRC32().apply { update(name) }.value
            return if (bytes.uint(fieldStart + 1) == crc) bytes.copyOfRange(fieldStart + 5, fieldEnd) else null
        }
        offset = fieldEnd
    }
    return null
}

private fun readCentralDirectory(channel: SeekableByteChannel): ByteArray {
    val fileSize = channel.size()
    val tailSize = minOf(fileSize, ZIP_TAIL_SIZE.toLong() + ZIP64_LOCATOR_SIZE).toInt()
    val tailStart = fileSize - tailSize
    val tail = channel.readAt(tailStart, tailSize)
    val end = findZipEnd(tail)
    if (end == -1) return ByteArray(0)

    var size = tail.uint(end + 12)
    var start = tail.uint(end + 16)
    var directoryEnd = tailStart + end
    val locator = end - ZIP64_LOCATOR_SIZE
    if (locator >= 0 && tail.uint(locator) == SIGNATURE_ZIP64_LOCATOR) {
        val zip64Start = tail.long(locator + 8)
        val zip64End = channel.readAt(zip64Start, ZIP64_EOCD_SIZE)
        if (zip64End.size == ZIP64_EOCD_SIZE && zip64End.uint(0) == SIGNATURE_ZIP64_EOCD) {
            size = zip64End.long(40)
            start = zip64End.long(48)
            directoryEnd = zip64Start
        }
    }
    if (size !in 0..MAX_DIRECTORY_SIZE) throw IOException("ZIP central directory is too large: $size")
    val directory = channel.readAt(start, size.toInt())
    if (directory.size < CENTRAL_HEADER_SIZE || directory.uint(0) == SIGNATURE_CENTRAL_HEADER) return directory
    // Перед архивом что-то есть (самораспаковывающийся): смещения внутри — от его начала, а не от начала файла
    return channel.readAt(directoryEnd - size, size.toInt())
}

// Кусок с offset; у конца файла — короче
private fun SeekableByteChannel.readAt(offset: Long, size: Int): ByteArray {
    if (offset < 0) return ByteArray(0)
    position(offset)
    val buffer = ByteBuffer.allocate(size)
    while (buffer.hasRemaining()) {
        if (read(buffer) <= 0) break
    }
    return buffer.array().copyOf(buffer.position())
}

private fun ByteArray.ushort(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.uint(offset: Int): Long = ushort(offset).toLong() or (ushort(offset + 2).toLong() shl 16)

private fun ByteArray.long(offset: Int): Long = uint(offset) or (uint(offset + 4) shl 32)
