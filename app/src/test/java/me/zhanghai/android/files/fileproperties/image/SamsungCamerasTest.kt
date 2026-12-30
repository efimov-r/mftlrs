/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungCamerasTest {
    @Test
    fun s24Ultra_allCameras() {
        // Пары из EXIF снимков, сделанных каждой камерой
        assertEquals(SamsungCamera.UltraWide(0.6), camera("Galaxy S24 Ultra", 2.2, 2.2))
        assertEquals(SamsungCamera.Main, camera("Galaxy S24 Ultra", 6.3, 1.7))
        assertEquals(SamsungCamera.Telephoto(3.0), camera("Galaxy S24 Ultra", 7.9, 2.4))
        assertEquals(SamsungCamera.Telephoto(5.0), camera("Galaxy S24 Ultra", 18.6, 3.4))
        assertEquals(SamsungCamera.Front, camera("Galaxy S24 Ultra", 3.3, 2.2))
    }

    @Test
    fun model_nameVariants() {
        for (model in listOf("Galaxy S23 Ultra", "Samsung Galaxy S23 Ultra", "Samsung S23 Ultra", "galaxy s23 ultra ")) {
            assertEquals(model, SamsungCamera.Telephoto(10.0), camera(model, 27.2, 4.9))
        }
        assertEquals(SamsungCamera.Main, camera("Galaxy S21 5G", 5.4, 1.8))
        assertEquals(SamsungCamera.Main, camera("Galaxy Z Fold2 5G", 5.0, 1.8))
    }

    @Test
    fun model_codeWithRegion() {
        for (model in listOf("SM-S908B", "SM-S908U1", "SM-S9080", "SC-52C", "SCG14")) {
            assertEquals(model, SamsungCamera.Telephoto(10.0), camera(model, 27.2, 4.9))
        }
        assertEquals(SamsungCamera.Main, camera("SM-G781B (r8q)", 5.4, 1.8))
        assertEquals(SamsungCamera.Main, camera("SC51Aa", 5.4, 1.8))
    }

    @Test
    fun model_similarNamesAreDifferentPhones() {
        // 7,9 мм есть у S24 Ultra, у S24, S24+ и S24 FE телефото другое
        for (model in listOf("Galaxy S24", "Galaxy S24+", "Galaxy S24 FE")) {
            assertNull(model, camera(model, 7.9, 2.4))
            assertEquals(model, SamsungCamera.Telephoto(3.0), camera(model, 7.0, 2.4))
        }
        assertEquals(SamsungCamera.Main, camera("Galaxy Z Fold8 Ultra", 6.25, 1.7))
        assertNull(camera("Galaxy Z Fold8", 6.25, 1.7))
    }

    @Test
    fun model_notInTable() {
        for (model in listOf("Galaxy S10", "Galaxy A54", "Galaxy Z Flip5", "Galaxy Note20 Ultra", "SM-G975F", "Galaxy")) {
            assertNull(model, camera(model, 5.4, 1.8))
        }
        assertNull(samsungShot("Google", "Galaxy S24 Ultra", 6.3, 1.7, 23, 1.0))
        assertNull(samsungShot(null, "Galaxy S24 Ultra", 6.3, 1.7, 23, 1.0))
        assertNull(samsungShot("samsung", null, 6.3, 1.7, 23, 1.0))
    }

    @Test
    fun phone_byBuildModel() {
        // На каких телефонах камеру показывать: Build.MODEL — код, и без данных о камерах тоже
        for (model in listOf("SM-S928B", "SM-S9280", "SC-52E", "SCG26")) {
            assertEquals(model, "S24 Ultra", samsungPhone("samsung", model)?.name)
        }
        assertEquals("Z Fold8", samsungPhone("samsung", "SM-F971B")?.name)
        assertEquals("Z Fold8 Ultra", samsungPhone("samsung", "SM-F976B")?.name)
        assertNotNull(samsungPhone("samsung", "SM-F968N"))
        for (model in listOf("SM-A556B", "SM-X910", "SM-F741B")) { // Galaxy A, планшет, Flip
            assertNull(model, samsungPhone("samsung", model))
        }
        assertNull(samsungPhone("Google", "SM-S928B"))
    }

    @Test
    fun lens_smallDifferenceIsSameCamera() {
        assertEquals(SamsungCamera.UltraWide(0.5), camera("SM-G988B", 2.22, 2.2))
        assertEquals(SamsungCamera.Telephoto(1.1), camera("SM-G981B", 5.87, 2.0))
        assertEquals(SamsungCamera.Main, camera("Galaxy S23 FE", 5.5, 1.8))
        assertEquals(SamsungCamera.UltraWide(0.6), camera("Galaxy Z Fold6", 1.74, 2.2))
    }

    @Test
    fun lens_unknownOrIncomplete() {
        assertNull(camera("Galaxy S24 Ultra", 4.3, 1.7))
        assertNull(camera("Galaxy S24 Ultra", 6.3, 2.4))
        assertNull(camera("Galaxy S24 Ultra", null, 1.7))
        assertEquals(SamsungCamera.UltraWide(0.6), camera("Galaxy S24+", 2.2, null))
    }

    @Test
    fun table_phonesAreUnambiguous() {
        val names = SAMSUNG_PHONES.map { it.name }
        assertEquals(names.distinct(), names)
        val codes = SAMSUNG_PHONES.flatMap { it.codes }
        for (code in codes) assertEquals(code, 1, codes.count { it.startsWith(code) })
        for (phone in SAMSUNG_PHONES) assertTrue(phone.name, phone.codes.isNotEmpty())
    }

    @Test
    fun table_camerasOfOnePhoneDoNotOverlap() {
        for (phone in SAMSUNG_PHONES) {
            for (lens in phone.lenses) {
                // Без диафрагмы: её в EXIF может не быть
                val cameras = phone.lenses.filter { it.matches(lens.focalLength, null) }.map { it.camera }.distinct()
                assertEquals("${phone.name}, ${lens.focalLength}", listOf(lens.camera), cameras)
            }
        }
    }

    @Test
    fun table_zoomGrowsWithFocalLength() {
        for (phone in SAMSUNG_PHONES) {
            val zooms = phone.lenses.sortedBy { it.focalLength }.mapNotNull { it.camera.zoom }
            assertEquals(phone.name, zooms.distinct().sorted(), zooms)
        }
    }

    @Test
    fun zoom_untilS24IsDigitalZoomRatio() {
        // S24 Ultra: эквивалент у объектива постоянный, 5× в темноте снимает камера 3×
        assertZoom(1.0, null, shot("Galaxy S24 Ultra", 6.3, 1.7, 23, 1.0))
        assertZoom(2.0, 2.0, shot("Galaxy S24 Ultra", 6.3, 1.7, 23, 2.0))
        assertZoom(3.0, null, shot("Galaxy S24 Ultra", 7.9, 2.4, 69, 3.0))
        assertZoom(5.0, 5.0, shot("Galaxy S24 Ultra", 7.9, 2.4, 69, 5.0))
        assertZoom(5.0, null, shot("Galaxy S24 Ultra", 18.6, 3.4, 115, 5.0))
        assertZoom(36.3, 36.3, shot("Galaxy S22 Ultra", 27.2, 4.9, 230, 36.3))
    }

    @Test
    fun zoom_sinceS25IsEquivalent() {
        // DigitalZoomRatio здесь — от объектива: 10× камерой 5× — это 2
        assertZoom(1.0, null, shot("Galaxy S25 Ultra", 6.3, 1.7, 23, 1.0))
        assertZoom(2.0, 2.0, shot("Galaxy S25 Ultra", 6.3, 1.7, 46, 2.0))
        assertZoom(5.0, null, shot("Galaxy S25 Ultra", 18.6, 3.4, 115, 1.0))
        assertZoom(10.0, 10.0, shot("Galaxy S25 Ultra", 18.6, 3.4, 230, 2.0))
        assertZoom(30.0, 30.0, shot("Galaxy Z Fold7", 7.0, 2.4, 690, 10.0))
    }

    @Test
    fun zoom_ultraWide() {
        // До S24 1× вблизи и 0,6× записаны одинаково, с S25 — по-разному
        assertZoom(null, null, shot("Galaxy S24 Ultra", 2.2, 2.2, 13, 1.0))
        assertZoom(13 / 23.0, null, shot("Galaxy S25 Ultra", 2.2, 1.9, 13, 1.0))
        assertZoom(1.0, 1.0, shot("Galaxy S25 Ultra", 2.2, 1.9, 23, 1.66))
    }

    @Test
    fun zoom_smallDifferenceIsShown() {
        assertZoom(1.11, 1.11, shot("Galaxy S22", 5.4, 1.8, 23, 1.11))
        assertZoom(1.04, null, shot("Galaxy S22", 5.4, 1.8, 23, 1.04)) // «1×» и «1×»
        assertZoom(1.0, null, shot("Galaxy S21", 5.9, 2.0, 28, 1.0)) // «телефото» 1,1× без обрезки пишет 1
        assertZoom(3.0, 3.0, shot("Galaxy S21", 5.9, 2.0, 28, 3.0))
    }

    @Test
    fun zoom_unknown() {
        assertZoom(null, null, shot("Galaxy S24 Ultra", 3.3, 2.2, 25, 1.17)) // фронтальная
        assertZoom(null, null, shot("Galaxy S24 Ultra", 6.3, 1.7, 23, null))
        assertZoom(null, null, shot("Galaxy S23 Ultra", 6.3, 1.7, 23, 0.0))
        assertZoom(null, null, shot("Galaxy S25 Ultra", 18.6, 3.4, 4, 1.0))
        assertZoom(null, null, shot("Galaxy S25 Ultra", 18.6, 3.4, null, 1.0))
    }

    @Test
    fun table_zoomSchemeByGeneration() {
        for (phone in SAMSUNG_PHONES.filter { it.lenses.isNotEmpty() }) {
            val isNew = Regex("S2[5-9].*|Z Fold[7-9].*").matches(phone.name)
            assertEquals(phone.name, isNew, phone.hasCroppedEquivalent)
        }
    }

    private fun camera(model: String, focalLength: Double?, fNumber: Double?): SamsungCamera? =
        samsungShot("samsung", model, focalLength, fNumber, null, null)?.camera

    private fun shot(
        model: String,
        focalLength: Double,
        fNumber: Double,
        focalLength35mm: Int?,
        digitalZoomRatio: Double?,
    ): SamsungShot = samsungShot("samsung", model, focalLength, fNumber, focalLength35mm, digitalZoomRatio)!!

    private fun assertZoom(zoom: Double?, zoomUnlikeCamera: Double?, shot: SamsungShot) {
        assertEquals(zoom, shot.zoom)
        assertEquals(zoomUnlikeCamera, shot.zoomUnlikeCamera)
    }
}
