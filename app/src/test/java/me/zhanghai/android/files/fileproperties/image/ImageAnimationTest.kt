/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ImageAnimationTest {
    @Test
    fun gif_oneFrameIsStill() {
        assertFalse(isAnimated(gif(frameCount = 1)))
    }

    @Test
    fun gif_twoFramesIsAnimated() {
        assertTrue(isAnimated(gif(frameCount = 2)))
    }

    @Test
    fun png_acTLBeforeIdatIsAnimated() {
        assertTrue(isAnimated(png("IHDR", "acTL", "IDAT", "IEND")))
        assertFalse(isAnimated(png("IHDR", "IDAT", "IEND")))
    }

    @Test
    fun webp_animationFlag() {
        assertTrue(isAnimated(webp(flags = 0x02)))
        assertFalse(isAnimated(webp(flags = 0x00)))
    }

    @Test
    fun heif_sequenceBrand() {
        assertTrue(isAnimated(ftyp("avis", "avif", "msf1")))
        assertFalse(isAnimated(ftyp("heic", "mif1", "heic")))
    }

    @Test
    fun truncatedOrUnknownIsStill() {
        assertFalse(isAnimated(gif(frameCount = 2).copyOf(20)))
        assertFalse(isAnimated("plain text".toByteArray()))
    }

    private fun isAnimated(bytes: ByteArray): Boolean = isAnimatedImage(ByteArrayInputStream(bytes))

    // GIF без глобальной палитры; кадр — дескриптор, палитры нет, размер кода LZW, один подблок данных
    private fun gif(frameCount: Int): ByteArray {
        val frames = (1..frameCount).flatMap {
            listOf(0x21, 0xF9, 0x04, 0x00, 0x0A, 0x00, 0x00, 0x00) + // расширение управления графикой
                listOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0x00) + // дескриптор кадра 1 × 1
                listOf(0x02, 0x02, 0x44, 0x01, 0x00) // LZW: размер кода, подблок из двух байт, конец
        }
        val screen = listOf(1, 0, 1, 0, 0x00, 0, 0)
        return "GIF89a".toByteArray() + bytes(screen + frames + listOf(0x3B))
    }

    private fun png(vararg chunkTypes: String): ByteArray {
        var result = bytes(listOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        for (type in chunkTypes) {
            result += bytes(listOf(0, 0, 0, 1)) + type.toByteArray() + ByteArray(1) + ByteArray(4)
        }
        return result
    }

    private fun webp(flags: Int): ByteArray =
        "RIFF".toByteArray() + ByteArray(4) + "WEBPVP8X".toByteArray() + bytes(listOf(10, 0, 0, 0, flags)) +
            ByteArray(9)

    private fun ftyp(majorBrand: String, vararg compatibleBrands: String): ByteArray {
        val size = 16 + 4 * compatibleBrands.size
        return bytes(listOf(0, 0, 0, size)) + "ftyp$majorBrand".toByteArray() + ByteArray(4) +
            compatibleBrands.joinToString("").toByteArray()
    }

    private fun bytes(values: List<Int>): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
