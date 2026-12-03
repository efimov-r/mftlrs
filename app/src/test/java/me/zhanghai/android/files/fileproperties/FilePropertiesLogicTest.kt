/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import me.zhanghai.android.files.fileproperties.checksum.ChecksumAlgorithm as Algorithm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FilePropertiesLogicTest {
    // Сравнение контрольной суммы

    private val checksums = mapOf(Algorithm.CRC32 to "0a1b2c3d", Algorithm.MD5 to "0a1b2c3d4e5f")

    @Test
    fun compareChecksum_emptyOrSpaces() {
        assertEquals(ChecksumCompareResult.Empty, compareChecksum(checksums, ""))
        assertEquals(ChecksumCompareResult.Empty, compareChecksum(checksums, "  \n"))
    }

    @Test
    fun compareChecksum_fullMatchIgnoresCaseAndSpaces() {
        assertEquals(ChecksumCompareResult.Match(Algorithm.MD5), compareChecksum(checksums, " 0A1B2C3D4E5F\n"))
    }

    @Test
    fun compareChecksum_fullMatchWinsOverPrefix() {
        // «0a1b2c3d» — вся CRC32 и начало MD5
        assertEquals(ChecksumCompareResult.Match(Algorithm.CRC32), compareChecksum(checksums, "0a1b2c3d"))
    }

    @Test
    fun compareChecksum_prefixAndNoMatch() {
        assertEquals(ChecksumCompareResult.PrefixMatch(Algorithm.CRC32), compareChecksum(checksums, "0a1b"))
        assertEquals(ChecksumCompareResult.NoMatch, compareChecksum(checksums, "ff"))
    }

    // Камера из EXIF

    @Test
    fun equipment_variants() {
        assertEquals(Equipment.One("Canon EOS 5D"), equipment("Canon", "Canon EOS 5D"))
        assertEquals(Equipment.One("canon EOS 5D"), equipment("Canon", "canon EOS 5D"))
        assertEquals(Equipment.MakeAndModel("Google", "Pixel 8"), equipment("Google", "Pixel 8"))
        assertEquals(Equipment.One("Google"), equipment("Google", null))
        assertEquals(Equipment.One("Pixel 8"), equipment(null, "Pixel 8"))
        assertNull(equipment(null, null))
    }

    // Выдержка

    @Test
    fun shutterSpeed_longIsSeconds() {
        assertEquals(ShutterSpeed.Seconds(1.0), shutterSpeed(0.0))
        assertEquals(ShutterSpeed.Seconds(4.0), shutterSpeed(-2.0))
        assertEquals(ShutterSpeed.Seconds(1.4), shutterSpeed(-0.5)) // 2^0,5 ≈ 1,414
    }

    @Test
    fun shutterSpeed_shortIsFraction() {
        assertEquals(ShutterSpeed.Fraction(2), shutterSpeed(0.5)) // 2^0,5 ≈ 1,41 → 1 + 1
        assertEquals(ShutterSpeed.Fraction(129), shutterSpeed(7.0))
    }

    // Битрейт

    @Test
    fun bitRate_belowMegabitIsKilobits() {
        assertEquals(BitRate.Kilobits(320), bitRate(320_000))
        assertEquals(BitRate.Kilobits(999), bitRate(999_999))
    }

    @Test
    fun bitRate_fromMegabitIsMegabitsWithOneDigit() {
        assertEquals(BitRate.Megabits(1.0), bitRate(1_000_000))
        assertEquals(BitRate.Megabits(1.5), bitRate(1_450_000))
        assertEquals(BitRate.Megabits(12.3), bitRate(12_345_678))
    }

    // Номер трека или диска

    @Test
    fun numberInSet_numberAndTotal() {
        assertEquals(NumberInSet(3, null), numberInSet("3"))
        assertEquals(NumberInSet(3, null), numberInSet("03"))
        assertEquals(NumberInSet(3, 12), numberInSet("3/12"))
        assertEquals(NumberInSet(3, 12), numberInSet(" 3 / 12 "))
    }

    @Test
    fun numberInSet_zeroTotalIsNoTotal() {
        assertEquals(NumberInSet(3, null), numberInSet("3/0"))
    }

    @Test
    fun numberInSet_notNumbersIsNull() {
        assertNull(numberInSet("A1"))
        assertNull(numberInSet("3/"))
        assertNull(numberInSet("1/2/3"))
    }

    // Мегапиксели

    @Test
    fun megapixels_oneDigitAndTinyIsNull() {
        assertEquals(12.0, megapixels(4000, 3000)!!, 0.0)
        assertEquals(12.2, megapixels(4032, 3024)!!, 0.0)
        assertEquals(0.3, megapixels(640, 480)!!, 0.0)
        assertNull(megapixels(48, 48))
    }

    // Фокусное в 35-мм эквиваленте

    @Test
    fun focalLength35mm_tagWins() {
        assertEquals(26, focalLength35mm(4.7, 26, null, null, null, null, null))
    }

    @Test
    fun focalLength35mm_fromFocalPlane() {
        // Матрица 6,4 × 4,8 мм (10 000 пикселей на см), диагональ 8 мм: 4,7 × 43,27 / 8 ≈ 25
        assertEquals(25, focalLength35mm(4.7, 0, 10_000.0, 10_000.0, 3, 6400, 4800))
        // Без единицы — дюйм: 25 400 пикселей на дюйм — те же 10 000 на см
        assertEquals(25, focalLength35mm(4.7, null, 25_400.0, 25_400.0, null, 6400, 4800))
    }

    @Test
    fun focalLength35mm_noDataIsNull() {
        assertNull(focalLength35mm(4.7, null, null, null, null, 6400, 4800))
        assertNull(focalLength35mm(null, null, 10_000.0, 10_000.0, 3, 6400, 4800))
        assertNull(focalLength35mm(4.7, null, 10_000.0, 10_000.0, 1, 6400, 4800))
    }

    // Вспышка

    @Test
    fun flashFired_bits() {
        assertEquals(true, flashFired(0x01))
        assertEquals(true, flashFired(0x19))
        assertEquals(false, flashFired(0x00))
        assertEquals(false, flashFired(0x10))
        assertNull(flashFired(0x20))
    }

    // Место по ISO 6709

    @Test
    fun iso6709Location_degrees() {
        assertEquals(MediaLocation(48.8584, 2.2945, null), iso6709Location("+48.8584+002.2945/"))
        assertEquals(MediaLocation(-33.8568, 151.2153, null), iso6709Location("-33.8568+151.2153"))
        assertEquals(MediaLocation(0.0, 0.0, null), iso6709Location("+0+0/"))
    }

    @Test
    fun iso6709Location_altitude() {
        assertEquals(MediaLocation(48.8584, 2.2945, 35.0), iso6709Location("+48.8584+002.2945+035.000/"))
        assertEquals(MediaLocation(-12.5, -77.1, -10.5), iso6709Location("-12.5-077.1-010.5/"))
        assertEquals(MediaLocation(48.8584, 2.2945, 35.0), iso6709Location("+48.8584+002.2945+35CRSWGS_84/"))
    }

    @Test
    fun iso6709Location_invalidIsNull() {
        assertNull(iso6709Location(""))
        assertNull(iso6709Location("+48.8584/"))
        assertNull(iso6709Location("48.8584 2.2945"))
        assertNull(iso6709Location("+4851.50+00217.67/")) // минуты — вне диапазона
    }

    // Кодеки

    @Test
    fun codecName_knownAndUnknown() {
        assertEquals("AAC", codecName("audio/mp4a-latm"))
        assertEquals("HEVC", codecName("video/HEVC"))
        assertEquals("WMA", codecName("audio/x-wma"))
        assertEquals(true, isLosslessAudio("audio/flac"))
        assertEquals(false, isLosslessAudio("audio/mpeg"))
    }
}
