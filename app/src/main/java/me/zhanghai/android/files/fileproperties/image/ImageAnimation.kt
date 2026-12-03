/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import me.zhanghai.android.files.fileproperties.basic.isoBmffBrands
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

// Анимация по заголовку, без декодирования: GIF — есть второй кадр, PNG — чанк acTL до IDAT (APNG), WebP — флаг
// анимации в VP8X, HEIF и AVIF — бренд последовательности в ftyp. Другие форматы и битый файл — false. Число кадров и
// длительность система не отдаёт, поэтому только «да / нет»
internal fun isAnimatedImage(input: InputStream): Boolean {
    val stream = DataInputStream(if (input.markSupported()) input else BufferedInputStream(input))
    stream.mark(HEADER_SIZE)
    val header = ByteArray(HEADER_SIZE)
    val headerSize = stream.readUpTo(header)
    stream.reset()

    return try {
        when {
            header.hasText(0, "GIF8") -> isAnimatedGif(stream)
            header.hasBytes(0, PNG_SIGNATURE) -> isAnimatedPng(stream)
            header.hasText(0, "RIFF") && header.hasText(8, "WEBP") ->
                header.hasText(12, "VP8X") && headerSize > 20 && header[20].toInt() and 0x02 != 0
            header.hasText(4, "ftyp") -> hasSequenceBrand(header, headerSize)
            else -> false
        }
    } catch (e: IOException) {
        false
    }
}

// Логический экран (7 байт после заголовка), глобальная палитра, затем блоки: 0x2C — кадр, 0x21 — расширение,
// 0x3B — конец
private fun isAnimatedGif(stream: DataInputStream): Boolean {
    stream.skipExactly(6)
    val screenDescriptor = ByteArray(7)
    stream.readFully(screenDescriptor)
    stream.skipColorTable(screenDescriptor[4].toInt())
    var frameCount = 0
    while (true) {
        when (stream.read()) {
            0x2C -> {
                if (++frameCount >= 2) return true
                val imageDescriptor = ByteArray(9)
                stream.readFully(imageDescriptor)
                stream.skipColorTable(imageDescriptor[8].toInt())
                stream.skipExactly(1) // минимальный размер кода LZW
                stream.skipSubBlocks()
            }
            0x21 -> {
                stream.skipExactly(1) // метка расширения
                stream.skipSubBlocks()
            }
            else -> return false
        }
    }
}

// Чанки после сигнатуры: длина, тип, данные, CRC. acTL обязан стоять до первого IDAT
private fun isAnimatedPng(stream: DataInputStream): Boolean {
    stream.skipExactly(PNG_SIGNATURE.size.toLong())
    while (true) {
        val length = stream.readInt().toLong() and 0xFFFFFFFFL
        val type = ByteArray(4)
        stream.readFully(type)
        when {
            type.hasText(0, "acTL") -> return true
            type.hasText(0, "IDAT") || type.hasText(0, "IEND") -> return false
        }
        stream.skipExactly(length + 4)
    }
}

private fun hasSequenceBrand(header: ByteArray, headerSize: Int): Boolean {
    val brands = isoBmffBrands(header.copyOf(headerSize))
    return brands.any { it in SEQUENCE_BRANDS }
}

// Палитра — если старший бит упакованного байта: 3 × 2^(N + 1) байт
private fun DataInputStream.skipColorTable(packed: Int) {
    if (packed and 0x80 == 0) return
    skipExactly(3L * (1 shl ((packed and 0x07) + 1)))
}

private fun DataInputStream.skipSubBlocks() {
    while (true) {
        val size = read()
        if (size == -1) throw EOFException()
        if (size == 0) return
        skipExactly(size.toLong())
    }
}

private fun InputStream.skipExactly(count: Long) {
    var remaining = count
    while (remaining > 0) {
        val skipped = skip(remaining)
        if (skipped > 0) {
            remaining -= skipped
        } else {
            if (read() == -1) throw EOFException()
            --remaining
        }
    }
}

private fun InputStream.readUpTo(buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
        val count = read(buffer, total, buffer.size - total)
        if (count == -1) break
        total += count
    }
    return total
}

private fun ByteArray.hasText(offset: Int, text: String): Boolean =
    size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

private fun ByteArray.hasBytes(offset: Int, bytes: ByteArray): Boolean =
    size >= offset + bytes.size && bytes.indices.all { this[offset + it] == bytes[it] }

private const val HEADER_SIZE = 64

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

private val SEQUENCE_BRANDS = setOf("avis", "msf1", "hevc", "hevx")
