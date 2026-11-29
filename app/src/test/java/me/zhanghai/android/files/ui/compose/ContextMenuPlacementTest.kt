/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

private const val GAP = 8
private const val MIN_MENU_HEIGHT = 150
private const val ROW_SCALE = 384f / 400f // строка 400 px с отступом 8 px с каждой стороны
private const val DELTA = 0.01f

class ContextMenuPlacementTest {
    private val portrait = IntRect(0, 0, 400, 800)

    @Test
    fun menuBelow_alignedToPressedSide() {
        val row = Rect(0f, 100f, 400f, 172f)

        val left = placeContextMenu(portrait, row, ROW_SCALE, IntSize(250, 300), 50f, GAP, MIN_MENU_HEIGHT)
        val right = placeContextMenu(portrait, row, ROW_SCALE, IntSize(250, 300), 350f, GAP, MIN_MENU_HEIGHT)

        assertEquals(IntRect(8, 179, 258, 479), left.menu)
        assertEquals(Offset(0f, 0f), left.menuPivot)
        assertEquals(IntRect(142, 179, 392, 479), right.menu)
        assertEquals(Offset(1f, 0f), right.menuPivot)
        assertEquals(101.44f, left.lifted.top, DELTA)
    }

    @Test
    fun menuAbove_nearBottom() {
        val row = Rect(0f, 600f, 400f, 672f)

        val placement = placeContextMenu(portrait, row, ROW_SCALE, IntSize(250, 300), 50f, GAP, MIN_MENU_HEIGHT)

        assertEquals(IntRect(8, 293, 258, 593), placement.menu)
        assertEquals(Offset(0f, 1f), placement.menuPivot)
        assertEquals(601.44f, placement.lifted.top, DELTA)
    }

    @Test
    fun liftedMovesUp_whenMenuFitsNeitherBelowNorAbove() {
        val area = IntRect(0, 0, 400, 500)
        val row = Rect(0f, 200f, 400f, 272f)

        val placement = placeContextMenu(area, row, ROW_SCALE, IntSize(250, 300), 50f, GAP, MIN_MENU_HEIGHT)

        assertEquals(122.88f, placement.lifted.top, DELTA)
        assertEquals(IntRect(8, 200, 258, 500), placement.menu)
    }

    @Test
    fun menuBeside_inLowWideWindow() {
        val area = IntRect(0, 0, 800, 360)
        val tile = Rect(16f, 100f, 216f, 270f)

        val placement = placeContextMenu(area, tile, 1.04f, IntSize(250, 500), 100f, GAP, MIN_MENU_HEIGHT)

        assertEquals(IntRect(228, 0, 478, 360), placement.menu)
        assertEquals(Offset(0f, 0f), placement.menuPivot)
    }

    @Test
    fun liftedToTop_menuScrolls_whenNothingFits() {
        val area = IntRect(0, 0, 400, 360)
        val row = Rect(0f, 100f, 400f, 172f)

        val placement = placeContextMenu(area, row, ROW_SCALE, IntSize(250, 500), 50f, GAP, MIN_MENU_HEIGHT)

        assertEquals(0f, placement.lifted.top, DELTA)
        assertEquals(IntRect(8, 77, 258, 360), placement.menu)
    }

    @Test
    fun lifted_staysInArea_whenItemIsPartlyHidden() {
        val row = Rect(0f, -30f, 400f, 42f)

        val placement = placeContextMenu(portrait, row, ROW_SCALE, IntSize(250, 100), 50f, GAP, MIN_MENU_HEIGHT)

        assertEquals(0f, placement.lifted.top, DELTA)
        assertEquals(77, placement.menu.top)
    }

    @Test
    fun tileOnRight_menuAlignedToItsRightEdge_evenPressedOnItsLeftHalf() {
        val tile = Rect(220f, 100f, 400f, 270f)

        val placement = placeContextMenu(portrait, tile, 1f, IntSize(250, 300), 230f, GAP, MIN_MENU_HEIGHT)

        assertEquals(IntRect(150, 278, 400, 578), placement.menu)
        assertEquals(Offset(1f, 0f), placement.menuPivot)
    }

    @Test
    fun twoColumnTileWiderThanHalfArea_menuOnItsSide() {
        val area = IntRect(15, 0, 705, 1500) // телефон: плитка 360 px шире половины места (345 px)
        val tile = Rect(360f, 249f, 720f, 600f)

        val placement = placeContextMenu(area, tile, 1f, IntSize(283, 300), 520f, GAP, MIN_MENU_HEIGHT)

        assertEquals(705, placement.menu.right)
        assertEquals(Offset(1f, 0f), placement.menuPivot)
    }
}
