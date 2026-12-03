/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import java.util.zip.Inflater

// Раздел «Шрифт»: TrueType и OpenType, коллекция TTC (первый шрифт и число шрифтов), WOFF (таблицы сжаты zlib). Из
// таблиц — name (семейство, начертание, версия, дизайнер, лицензия и ссылка на неё, авторское право), maxp (глифы), fvar
// (оси переменного шрифта). Файл не читается целиком: только оглавление и эти таблицы
internal object FontInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val metadata = file.path.useChannel { channel ->
            readFontMetadata { offset, length -> channel.readAt(offset, length) }
        } ?: return emptyList()

        return buildList {
            this += field(R.string.file_properties_media_format, plain(metadata.format))
            addText(R.string.file_properties_info_family, metadata.family)
            addText(R.string.file_properties_info_style, metadata.style, isCopyable = false)
            addText(R.string.file_properties_apk_version, metadata.version, isCopyable = false)
            addText(R.string.file_properties_info_designer, metadata.designer)
            metadata.license?.let { license -> // у шрифтов Windows — абзац EULA, бывает и весь текст OFL
                this += field(
                    label = R.string.file_properties_info_license,
                    text = plain(license),
                    copyText = license,
                    maxLines = LICENSE_MAX_LINES,
                )
            }
            addText(R.string.file_properties_info_license_url, metadata.licenseUrl)
            addText(R.string.file_properties_image_copyright, metadata.copyright)
            addNumber(R.string.file_properties_info_glyphs, metadata.glyphs?.toLong())
            if (metadata.axes.isNotEmpty()) {
                addText(R.string.file_properties_info_axes, metadata.axes.joinToString(", "), isCopyable = false)
            }
            addNumber(R.string.file_properties_info_collection, metadata.collectionSize?.toLong())
        }
    }
}

internal data class FontMetadata(
    val format: String,
    val collectionSize: Int?,
    val family: String?,
    val style: String?,
    val version: String?,
    val designer: String?,
    val license: String?,
    val licenseUrl: String?,
    val copyright: String?,
    val glyphs: Int?,
    val axes: List<String>,
)

// read(offset, length) — кусок файла (у конца короче). Не шрифт — null
internal fun readFontMetadata(read: (Long, Int) -> ByteArray): FontMetadata? {
    val head = read(0, 12)
    if (head.size < 12) return null
    return when (head.tag(0)) {
        "ttcf" -> {
            val count = head.u32(8).toInt()
            val firstOffset = read(12, 4).takeIf { it.size == 4 }?.u32(0) ?: return null
            readSfnt(read, firstOffset)?.copy(collectionSize = count)
        }
        "wOFF" -> readWoff(read)
        "OTTO", "true", "\u0000\u0001\u0000\u0000" -> readSfnt(read, 0)
        else -> null
    }
}

private fun readSfnt(read: (Long, Int) -> ByteArray, offset: Long): FontMetadata? {
    val header = read(offset, 12)
    if (header.size < 12) return null
    val tableCount = header.u16(4)
    val records = read(offset + 12, tableCount * 16)
    val tables = (0 until tableCount).filter { (it + 1) * 16 <= records.size }.associate { index ->
        records.tag(index * 16) to (records.u32(index * 16 + 8) to records.u32(index * 16 + 12))
    }
    fun table(tag: String): ByteArray? =
        tables[tag]?.let { (tableOffset, length) -> read(tableOffset, minOf(length, MAX_TABLE_SIZE).toInt()) }
    return fontMetadata(if (header.tag(0) == "OTTO") "OpenType (CFF)" else "TrueType", ::table)
}

// WOFF: заголовок 44 байта, оглавление по 20 байт: тег, смещение, сжатая и исходная длина
private fun readWoff(read: (Long, Int) -> ByteArray): FontMetadata? {
    val header = read(0, 44)
    if (header.size < 44) return null
    val tableCount = header.u16(12)
    val directory = read(44, tableCount * 20)
    val tables = (0 until tableCount).filter { (it + 1) * 20 <= directory.size }.associate { index ->
        val base = index * 20
        directory.tag(base) to Triple(directory.u32(base + 4), directory.u32(base + 8), directory.u32(base + 12))
    }
    fun table(tag: String): ByteArray? {
        val (offset, compressedLength, length) = tables[tag] ?: return null
        if (length > MAX_TABLE_SIZE || compressedLength > MAX_TABLE_SIZE) return null
        val data = read(offset, compressedLength.toInt())
        return if (compressedLength < length) inflateTable(data, length.toInt()) else data
    }
    return fontMetadata("WOFF", ::table)
}

// Записи таблицы name по nameID: 0 — авторское право, 1/16 — семейство, 2/17 — начертание, 5 — версия, 8/9 — дизайнер,
// 13 — описание лицензии, 14 — ссылка на лицензию
private fun fontMetadata(format: String, table: (String) -> ByteArray?): FontMetadata {
    val names = table("name")?.let { parseFontNames(it) }.orEmpty()
    val glyphs = table("maxp")?.takeIf { it.size >= 6 }?.u16(4)
    val axes = table("fvar")?.let { parseFontAxes(it) }.orEmpty()
    return FontMetadata(
        format = format,
        collectionSize = null,
        family = names[16] ?: names[1],
        style = names[17] ?: names[2],
        version = names[5]?.removePrefix("Version ")?.removePrefix("version "),
        designer = names[9] ?: names[8],
        license = names[13],
        licenseUrl = names[14],
        copyright = names[0],
        glyphs = glyphs,
        axes = axes,
    )
}

// Таблица name: из записей одного nameID — Windows и английский (США), потом любой Windows, Unicode, Mac
internal fun parseFontNames(table: ByteArray): Map<Int, String> {
    if (table.size < 6) return emptyMap()
    val count = table.u16(2)
    val stringOffset = table.u16(4)
    val best = mutableMapOf<Int, Pair<Int, String>>()
    for (index in 0 until count) {
        val base = 6 + index * 12
        if (base + 12 > table.size) break
        val platform = table.u16(base)
        val encoding = table.u16(base + 2)
        val language = table.u16(base + 4)
        val nameId = table.u16(base + 6)
        val length = table.u16(base + 8)
        val start = stringOffset + table.u16(base + 10)
        if (start + length > table.size) continue
        val score = when {
            platform == 3 && language == 0x409 -> 3
            platform == 3 -> 2
            platform == 0 -> 1
            platform == 1 && encoding == 0 -> 0
            else -> continue
        }
        if ((best[nameId]?.first ?: -1) >= score) continue
        val charset = if (platform == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE
        val value = String(table, start, length, charset).trim()
        if (value.isNotEmpty()) best[nameId] = score to value
    }
    return best.mapValues { it.value.second }
}

// Таблица fvar: смещение массива осей (4), число осей (8), размер записи (10); у оси первые 4 байта — тег
internal fun parseFontAxes(table: ByteArray): List<String> {
    if (table.size < 16) return emptyList()
    val axesOffset = table.u16(4)
    val count = table.u16(8)
    val size = table.u16(10)
    return (0 until count).mapNotNull { index ->
        val base = axesOffset + index * size
        if (base + 4 <= table.size) table.tag(base).trim() else null
    }
}

private fun inflateTable(data: ByteArray, length: Int): ByteArray? {
    val inflater = Inflater()
    return try {
        inflater.setInput(data)
        val output = ByteArray(length)
        var total = 0
        while (total < length && !inflater.finished()) {
            val count = inflater.inflate(output, total, length - total)
            if (count == 0 && inflater.needsInput()) break
            total += count
        }
        output
    } catch (e: Exception) {
        null
    } finally {
        inflater.end()
    }
}

private fun ByteArray.u16(offset: Int): Int = ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)

private fun ByteArray.u32(offset: Int): Long =
    ((this[offset].toLong() and 0xFF) shl 24) or ((this[offset + 1].toLong() and 0xFF) shl 16) or
        ((this[offset + 2].toLong() and 0xFF) shl 8) or (this[offset + 3].toLong() and 0xFF)

private fun ByteArray.tag(offset: Int): String = String(this, offset, 4, Charsets.ISO_8859_1)

private const val MAX_TABLE_SIZE = 4L * 1024 * 1024

private const val LICENSE_MAX_LINES = 3
