/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DENSITY = 3.75f // px на dp, телефон 1440 px в ширину
private const val TALL = (750 * DENSITY).toInt() // панель мест, px
private const val LOW = (400 * DENSITY).toInt() // «Вид и сортировка», px
private const val MIN_DISTANCE = 80 * DENSITY // FLING_MIN_DISTANCE, px

// Сдвиг на dp вниз от открытой панели — положение 0..1
private fun progressAfter(dp: Float, height: Int): Float = 1f - dp * DENSITY / height

// dp/с вниз — px/с
private fun velocity(dpPerSecond: Float): Float = dpPerSecond * DENSITY

private fun isDismissed(dp: Float, dpPerSecond: Float, height: Int): Boolean =
    isSheetDismissed(progressAfter(dp, height), velocity(dpPerSecond), height, MIN_DISTANCE)

class PageSheetTest {
    @Test
    fun releasedWithoutMovementStays() {
        assertFalse(isDismissed(0f, 0f, TALL))
    }

    @Test
    fun slowDragBelowHalfDismisses() {
        assertTrue(isDismissed(400f, 50f, TALL))
    }

    @Test
    fun slowDragAboveHalfStays() {
        assertFalse(isDismissed(300f, 50f, TALL))
    }

    // Раньше закрывало: любая скорость больше 125 dp/с
    @Test
    fun accidentalShortFlickStays() {
        assertFalse(isDismissed(28f, 1000f, TALL))
    }

    // Резкий взмах на полстроки (на телефоне — 105 px за 8 мс): по одной инерции ушёл бы за середину
    @Test
    fun sharpHalfRowFlickStays() {
        assertFalse(isDismissed(28f, 3500f, TALL))
        assertFalse(isDismissed(70f, 5000f, TALL))
    }

    @Test
    fun deliberateFlickDismisses() {
        assertTrue(isDismissed(100f, 3000f, TALL))
    }

    @Test
    fun flickUpAfterDragBelowHalfStays() {
        assertFalse(isDismissed(450f, -2000f, TALL))
    }

    // Низкой панели до середины ближе — хватает броска слабее
    @Test
    fun lowSheetDismissesWithLighterFlick() {
        assertTrue(isDismissed(90f, 600f, LOW))
        assertFalse(isDismissed(90f, 600f, TALL))
    }

    @Test
    fun unmeasuredSheetUsesPosition() {
        assertFalse(isSheetDismissed(1f, velocity(5000f), 0, MIN_DISTANCE))
        assertTrue(isSheetDismissed(0.4f, 0f, 0, MIN_DISTANCE))
    }
}
