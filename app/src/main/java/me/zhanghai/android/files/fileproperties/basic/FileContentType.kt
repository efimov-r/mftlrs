/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.basic

// Тип файла по первым байтам — для строки «Тип», когда расширение говорит другое. Только частые форматы с надёжной
// сигнатурой; без Android — проверяется unit-тестами

internal data class ContentType(val mimeType: String, val extension: String)

// Сколько байт читать с начала файла: хватает на сигнатуру и бренды ISO BMFF (ftyp)
internal const val CONTENT_TYPE_HEADER_SIZE = 64

internal fun detectContentType(header: ByteArray): ContentType? =
    when {
        header.startsWith(0xFF, 0xD8, 0xFF) -> JPEG
        header.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> PNG
        header.startsWithText("GIF87a") || header.startsWithText("GIF89a") -> GIF
        header.startsWithText("RIFF") && header.hasTextAt(8, "WEBP") -> WEBP
        header.startsWithText("RIFF") && header.hasTextAt(8, "WAVE") -> WAV
        header.hasTextAt(4, "ftyp") -> isoBmffContentType(isoBmffBrands(header))
        header.startsWithText("%PDF-") -> PDF
        header.startsWith(0x50, 0x4B, 0x03, 0x04) -> ZIP
        header.startsWith(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> SEVEN_ZIP
        header.startsWith(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) -> RAR
        header.startsWith(0x1F, 0x8B) -> GZIP
        header.startsWith(0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00) -> XZ
        header.startsWithText("ID3") -> MP3
        header.startsWithText("fLaC") -> FLAC
        header.startsWithText("OggS") -> OGG
        header.startsWith(0x1A, 0x45, 0xDF, 0xA3) -> MATROSKA
        else -> null
    }

// Расширение не соответствует содержимому — MIME по расширению не из семейства найденного типа. Звук считается
// совпадением с любым звуком, ISO BMFF и Matroska — с любым звуком и видео: плееры их различают сами, а бренды и
// теги ID3 бывают у разных форматов. Архивы — основа многих форматов (APK, DOCX, EPUB, SVGZ, CBR…), поэтому
// несовпадение у них — только если по расширению это картинка (не SVG), звук, видео, текст или PDF
internal fun isContentTypeMismatch(detected: ContentType, extensionMimeType: String): Boolean {
    val mimeType = extensionMimeType.lowercase()
    val isAudio = mimeType.startsWith("audio/")
    val isVideo = mimeType.startsWith("video/")
    return when (detected) {
        MP3, FLAC, OGG, WAV -> !isAudio && mimeType != "application/ogg" && mimeType != "video/ogg"
        MP4, QUICKTIME, THREE_GPP, M4A, MATROSKA -> !isAudio && !isVideo
        HEIF, AVIF -> mimeType !in HEIF_MIME_TYPES
        ZIP, SEVEN_ZIP, RAR, GZIP, XZ ->
            (mimeType.startsWith("image/") && mimeType != "image/svg+xml") || isAudio || isVideo
                || mimeType.startsWith("text/") || mimeType == "application/pdf"
        else -> mimeType !in (MIME_TYPE_ALIASES[detected.mimeType] ?: setOf(detected.mimeType))
    }
}

// ISO BMFF: major brand и совместимые бренды из первого бокса ftyp. AVIF и HEIF бывают с major brand «mif1», поэтому
// смотрятся все бренды
private fun isoBmffContentType(brands: List<String>): ContentType =
    when {
        brands.any { it == "avif" || it == "avis" } -> AVIF
        brands.any { it in HEIF_BRANDS } -> HEIF
        brands.firstOrNull() == "M4A " || brands.firstOrNull() == "M4B " -> M4A
        brands.firstOrNull() == "qt  " -> QUICKTIME
        brands.firstOrNull()?.startsWith("3g") == true -> THREE_GPP
        else -> MP4
    }

// Бренды бокса ftyp: major brand (байты 8–11), затем совместимые с 16-го байта — сколько вмещает бокс и заголовок
internal fun isoBmffBrands(header: ByteArray): List<String> {
    if (header.size < 12 || !header.hasTextAt(4, "ftyp")) return emptyList()
    val boxSize = header.readInt(0)
    val end = minOf(if (boxSize >= 16) boxSize else 16, header.size)
    return buildList {
        add(header.textAt(8, 4))
        var offset = 16
        while (offset + 4 <= end) {
            add(header.textAt(offset, 4))
            offset += 4
        }
    }
}

private val HEIF_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")

private val HEIF_MIME_TYPES = setOf(
    "image/heif", "image/heic", "image/heif-sequence", "image/heic-sequence", "image/avif",
)

private val MIME_TYPE_ALIASES = mapOf(
    "image/jpeg" to setOf("image/jpeg", "image/pjpeg", "image/jpg"),
    "image/png" to setOf("image/png", "image/apng", "image/x-png"),
    "application/pdf" to setOf("application/pdf", "application/x-pdf"),
)

private val JPEG = ContentType("image/jpeg", "jpg")
private val PNG = ContentType("image/png", "png")
private val GIF = ContentType("image/gif", "gif")
private val WEBP = ContentType("image/webp", "webp")
private val HEIF = ContentType("image/heif", "heic")
private val AVIF = ContentType("image/avif", "avif")
private val WAV = ContentType("audio/x-wav", "wav")
private val MP4 = ContentType("video/mp4", "mp4")
private val M4A = ContentType("audio/mp4", "m4a")
private val QUICKTIME = ContentType("video/quicktime", "mov")
private val THREE_GPP = ContentType("video/3gpp", "3gp")
private val PDF = ContentType("application/pdf", "pdf")
private val ZIP = ContentType("application/zip", "zip")
private val SEVEN_ZIP = ContentType("application/x-7z-compressed", "7z")
private val RAR = ContentType("application/x-rar-compressed", "rar")
private val GZIP = ContentType("application/gzip", "gz")
private val XZ = ContentType("application/x-xz", "xz")
private val MP3 = ContentType("audio/mpeg", "mp3")
private val FLAC = ContentType("audio/flac", "flac")
private val OGG = ContentType("audio/ogg", "ogg")
private val MATROSKA = ContentType("video/x-matroska", "mkv")

private fun ByteArray.startsWith(vararg bytes: Int): Boolean =
    size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }

private fun ByteArray.startsWithText(text: String): Boolean = hasTextAt(0, text)

private fun ByteArray.hasTextAt(offset: Int, text: String): Boolean =
    size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

private fun ByteArray.textAt(offset: Int, length: Int): String =
    String(CharArray(length) { (this[offset + it].toInt() and 0xFF).toChar() })

private fun ByteArray.readInt(offset: Int): Int =
    (this[offset].toInt() and 0xFF shl 24) or (this[offset + 1].toInt() and 0xFF shl 16) or
        (this[offset + 2].toInt() and 0xFF shl 8) or (this[offset + 3].toInt() and 0xFF)
