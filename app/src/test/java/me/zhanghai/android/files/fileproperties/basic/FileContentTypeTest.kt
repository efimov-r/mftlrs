/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.basic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileContentTypeTest {
    @Test
    fun detect_imageSignatures() {
        assertEquals("image/jpeg", detectContentType(bytes(0xFF, 0xD8, 0xFF, 0xE0))?.mimeType)
        assertEquals("image/png", detectContentType(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))?.mimeType)
        assertEquals("image/gif", detectContentType("GIF89a".toByteArray())?.mimeType)
        assertEquals("image/webp", detectContentType("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray())?.mimeType)
    }

    @Test
    fun detect_isoBmffByBrands() {
        assertEquals("image/avif", detectContentType(ftyp("mif1", "miaf", "avif"))?.mimeType)
        assertEquals("image/heif", detectContentType(ftyp("heic", "mif1", "heic"))?.mimeType)
        assertEquals("audio/mp4", detectContentType(ftyp("M4A ", "isom"))?.mimeType)
        assertEquals("video/quicktime", detectContentType(ftyp("qt  ", "qt  "))?.mimeType)
        assertEquals("video/mp4", detectContentType(ftyp("isom", "iso2", "mp41"))?.mimeType)
    }

    @Test
    fun detect_unknownIsNull() {
        assertNull(detectContentType("hello, world".toByteArray()))
        assertNull(detectContentType(ByteArray(0)))
    }

    @Test
    fun mismatch_imagesOfDifferentTypes() {
        val png = detectContentType(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))!!
        assertTrue(isContentTypeMismatch(png, "image/jpeg"))
        assertTrue(isContentTypeMismatch(png, "application/octet-stream"))
        assertFalse(isContentTypeMismatch(png, "image/png"))
    }

    @Test
    fun mismatch_zipOnlyForMediaTextAndPdf() {
        val zip = detectContentType(bytes(0x50, 0x4B, 0x03, 0x04))!!
        assertFalse(isContentTypeMismatch(zip, "application/vnd.android.package-archive"))
        assertFalse(isContentTypeMismatch(zip, "application/epub+zip"))
        assertFalse(isContentTypeMismatch(zip, "application/octet-stream"))
        assertTrue(isContentTypeMismatch(zip, "image/jpeg"))
        assertTrue(isContentTypeMismatch(zip, "text/plain"))
        val gzip = detectContentType(bytes(0x1F, 0x8B, 0x08))!!
        assertFalse(isContentTypeMismatch(gzip, "image/svg+xml"))
    }

    @Test
    fun mismatch_audioAndVideoAreLenient() {
        val mp3 = detectContentType("ID3".toByteArray())!!
        assertFalse(isContentTypeMismatch(mp3, "audio/aac"))
        assertTrue(isContentTypeMismatch(mp3, "image/jpeg"))
        val mp4 = detectContentType(ftyp("isom", "mp41"))!!
        assertFalse(isContentTypeMismatch(mp4, "audio/mp4"))
        assertFalse(isContentTypeMismatch(mp4, "video/x-matroska"))
        assertTrue(isContentTypeMismatch(mp4, "image/jpeg"))
        val heif = detectContentType(ftyp("mif1", "heic"))!!
        assertFalse(isContentTypeMismatch(heif, "image/avif"))
        assertTrue(isContentTypeMismatch(heif, "image/jpeg"))
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    // Бокс ftyp: размер, «ftyp», major brand, версия, совместимые бренды
    private fun ftyp(majorBrand: String, vararg compatibleBrands: String): ByteArray {
        val size = 16 + 4 * compatibleBrands.size
        val sizeBytes = bytes(size ushr 24, size ushr 16 and 0xFF, size ushr 8 and 0xFF, size and 0xFF)
        return sizeBytes + "ftyp$majorBrand".toByteArray() + ByteArray(4) +
            compatibleBrands.joinToString("").toByteArray()
    }
}
