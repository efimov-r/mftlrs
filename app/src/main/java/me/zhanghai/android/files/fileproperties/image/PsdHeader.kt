/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

// Заголовок Photoshop (PSD, PSB): 26 байт — подпись «8BPS», версия, каналы, высота, ширина, бит на канал, цветовая
// модель (0 — битовая, 1 — оттенки серого, 2 — индексированные, 3 — RGB, 4 — CMYK, 7 — многоканальная, 8 — дуплекс,
// 9 — Lab)
class PsdHeader(val width: Int, val height: Int, val channels: Int, val depth: Int, val colorMode: Int)

const val PSD_HEADER_SIZE = 26

fun parsePsdHeader(bytes: ByteArray): PsdHeader? {
    if (bytes.size < PSD_HEADER_SIZE || String(bytes, 0, 4, Charsets.ISO_8859_1) != "8BPS") return null
    fun u16(offset: Int) = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    fun u32(offset: Int) = (u16(offset) shl 16) or u16(offset + 2)
    val version = u16(4)
    if (version != 1 && version != 2) return null
    return PsdHeader(width = u32(18), height = u32(14), channels = u16(12), depth = u16(22), colorMode = u16(24))
}
