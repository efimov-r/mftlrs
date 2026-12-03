/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem

// Раздел «Исполняемый файл»: заголовок ELF — 32 или 64 бит, архитектура, тип. Общий объект (ET_DYN) с интерпретатором
// (PT_INTERP) — программа (PIE), без него — библиотека
internal object ElfInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val elf = file.path.useChannel { channel ->
            readElf { offset, length -> channel.readAt(offset, length) }
        } ?: return listOf(field(R.string.file_properties_media_format, res(R.string.unknown)))

        return buildList {
            this += field(
                R.string.file_properties_media_format,
                InfoText.Join(
                    listOf(plain("ELF"), res(R.string.file_properties_audio_bits_per_sample_format, elf.bits)),
                    InfoSeparator.DOT,
                ),
            )
            this += field(R.string.file_properties_info_architecture, plain(elf.architecture))
            elf.type?.let { this += field(R.string.file_properties_basic_type, res(it)) }
        }
    }
}

// type — ресурс строки типа или null (неизвестный)
internal data class ElfHeader(val bits: Int, val architecture: String, val type: Int?)

internal fun readElf(read: (Long, Int) -> ByteArray): ElfHeader? {
    val header = read(0, 64)
    if (header.size < 52 || header[0] != 0x7F.toByte() || String(header, 1, 3, Charsets.ISO_8859_1) != "ELF") return null
    val is64Bit = header[4].toInt() == 2
    val isLittleEndian = header[5].toInt() != 2
    fun u16(bytes: ByteArray, offset: Int): Int {
        val first = bytes[offset].toInt() and 0xFF
        val second = bytes[offset + 1].toInt() and 0xFF
        return if (isLittleEndian) first or (second shl 8) else (first shl 8) or second
    }
    fun u32(bytes: ByteArray, offset: Int): Long {
        val first = u16(bytes, offset).toLong()
        val second = u16(bytes, offset + 2).toLong()
        return if (isLittleEndian) first or (second shl 16) else (first shl 16) or second
    }
    fun u64(bytes: ByteArray, offset: Int): Long {
        val first = u32(bytes, offset)
        val second = u32(bytes, offset + 4)
        return if (isLittleEndian) first or (second shl 32) else (first shl 32) or second
    }
    val elfType = u16(header, 16)
    val machine = u16(header, 18)
    val programHeaderOffset = if (is64Bit) u64(header, 32) else u32(header, 28)
    val programHeaderSize = u16(header, if (is64Bit) 54 else 42)
    val programHeaderCount = u16(header, if (is64Bit) 56 else 44)
    val hasInterpreter = if (programHeaderSize in 1..MAX_PROGRAM_HEADER_SIZE && programHeaderCount > 0) {
        val table = read(programHeaderOffset, minOf(programHeaderSize * programHeaderCount, MAX_PROGRAM_HEADERS_SIZE))
        (0 until programHeaderCount).any { index ->
            val offset = index * programHeaderSize
            offset + 4 <= table.size && u32(table, offset) == PT_INTERP
        }
    } else {
        false
    }
    val type = when (elfType) {
        1 -> R.string.file_properties_info_object
        2 -> R.string.file_properties_info_program
        3 -> if (hasInterpreter) R.string.file_properties_info_program else R.string.file_properties_info_library
        4 -> R.string.file_properties_info_core
        else -> null
    }
    return ElfHeader(if (is64Bit) 64 else 32, ELF_MACHINES[machine] ?: "0x%X".format(machine), type)
}

private const val PT_INTERP = 3L

private const val MAX_PROGRAM_HEADER_SIZE = 256

private const val MAX_PROGRAM_HEADERS_SIZE = 64 * 1024

private val ELF_MACHINES = mapOf(
    0x03 to "x86",
    0x08 to "MIPS",
    0x14 to "PowerPC",
    0x15 to "PowerPC 64",
    0x28 to "ARM",
    0x3E to "x86-64",
    0xB7 to "ARM64",
    0xF3 to "RISC-V",
    0x102 to "LoongArch",
)
