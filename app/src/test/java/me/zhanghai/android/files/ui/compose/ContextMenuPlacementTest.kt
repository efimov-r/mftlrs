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
private const val TILE_SCALE = 1.04f
private const val MIN_TILE_SCALE = 0.6f
private const val DELTA = 0.01f

class ContextMenuPlacementTest {
    private val portrait = IntRect(0, 0, 400, 800)

    // Узкое окно

    private fun placeRow(area: IntRect, row: Rect, menuSize: IntSize, pressX: Float = 50f): ContextMenuPlacement =
        placeContextMenu(area, row, ROW_SCALE, 1f, menuSize, pressX, true, GAP, MIN_MENU_HEIGHT)

    private fun placeTile(area: IntRect, tile: Rect, menuSize: IntSize, pressX: Float): ContextMenuPlacement =
        placeContextMenu(area, tile, TILE_SCALE, MIN_TILE_SCALE, menuSize, pressX, false, GAP, MIN_MENU_HEIGHT)

    @Test
    fun rowMenuBelow_alwaysFromLeftEdge() {
        val row = Rect(0f, 100f, 400f, 172f)

        val left = placeRow(portrait, row, IntSize(250, 300), pressX = 50f)
        val right = placeRow(portrait, row, IntSize(250, 300), pressX = 350f)

        assertEquals(IntRect(8, 179, 258, 479), left.menu)
        assertEquals(Offset(0f, 0f), left.menuPivot)
        assertEquals(left, right)
        assertEquals(101.44f, left.lifted.top, DELTA)
    }

    @Test
    fun menuAbove_nearBottom() {
        val row = Rect(0f, 600f, 400f, 672f)

        val placement = placeRow(portrait, row, IntSize(250, 300))

        assertEquals(IntRect(8, 293, 258, 593), placement.menu)
        assertEquals(Offset(0f, 1f), placement.menuPivot)
        assertEquals(601.44f, placement.lifted.top, DELTA)
    }

    @Test
    fun liftedMovesUp_whenMenuFitsNeitherBelowNorAbove() {
        val area = IntRect(0, 0, 400, 500)
        val row = Rect(0f, 200f, 400f, 272f)

        val placement = placeRow(area, row, IntSize(250, 300))

        assertEquals(122.88f, placement.lifted.top, DELTA)
        assertEquals(IntRect(8, 200, 258, 500), placement.menu)
    }

    // Строка не уменьшается: к верху, меню прокручивается
    @Test
    fun rowToTop_menuScrolls_whenNothingFits() {
        val area = IntRect(0, 0, 400, 360)
        val row = Rect(0f, 100f, 400f, 172f)

        val placement = placeRow(area, row, IntSize(250, 500))

        assertEquals(0f, placement.lifted.top, DELTA)
        assertEquals(72f * ROW_SCALE, placement.lifted.height, DELTA)
        assertEquals(IntRect(8, 77, 258, 360), placement.menu)
    }

    @Test
    fun lifted_staysInArea_whenItemIsPartlyHidden() {
        val row = Rect(0f, -30f, 400f, 42f)

        val placement = placeRow(portrait, row, IntSize(250, 100))

        assertEquals(0f, placement.lifted.top, DELTA)
        assertEquals(77, placement.menu.top)
    }

    @Test
    fun tileOnRight_menuAlignedToItsRightEdge_evenPressedOnItsLeftHalf() {
        val tile = Rect(220f, 100f, 400f, 270f)

        val placement = placeContextMenu(portrait, tile, 1f, MIN_TILE_SCALE, IntSize(250, 300), 230f, false, GAP,
            MIN_MENU_HEIGHT)

        assertEquals(IntRect(150, 278, 400, 578), placement.menu)
        assertEquals(Offset(1f, 0f), placement.menuPivot)
    }

    @Test
    fun twoColumnTileWiderThanHalfArea_menuOnItsSide() {
        val area = IntRect(15, 0, 705, 1500) // телефон: плитка 360 px шире половины места (345 px)
        val tile = Rect(360f, 249f, 720f, 600f)

        val placement = placeContextMenu(area, tile, 1f, MIN_TILE_SCALE, IntSize(283, 300), 520f, false, GAP,
            MIN_MENU_HEIGHT)

        assertEquals(705, placement.menu.right)
        assertEquals(Offset(1f, 0f), placement.menuPivot)
    }

    // Меню не влезает под плиткой обычного размера — плитка меньше, к верху, меню целиком под ней
    @Test
    fun tileShrinks_whenMenuFitsOnlyUnderSmallerTile() {
        val tile = Rect(0f, 300f, 200f, 500f)

        val placement = placeTile(portrait, tile, IntSize(250, 640), pressX = 50f)

        assertRect(Rect(24f, 0f, 176f, 152f), placement.lifted) // 0,76 от плитки
        assertEquals(IntRect(24, 160, 274, 800), placement.menu)
    }

    // Не влезает и под наименьшей — плитка наименьшая, к верху, меню прокручивается
    @Test
    fun tileAtMinScale_menuScrolls_whenEvenSmallestTileDoesNotFit() {
        val area = IntRect(0, 0, 400, 600)
        val tile = Rect(0f, 300f, 200f, 500f)

        val placement = placeTile(area, tile, IntSize(250, 640), pressX = 50f)

        assertRect(Rect(40f, 0f, 160f, 120f), placement.lifted)
        assertEquals(IntRect(40, 128, 290, 600), placement.menu)
    }

    // Широкое окно: элемент на месте, меню у места нажатия

    private val wide = IntRect(0, 0, 1200, 800)
    private val wideRow = Rect(300f, 200f, 1100f, 272f)

    @Test
    fun atPress_rightAndDown_liftedInPlace() {
        val placement = placeContextMenuAtPress(wide, wideRow, 0.98f, IntSize(250, 300), Offset(500f, 236f))

        assertEquals(IntRect(500, 236, 750, 536), placement.menu)
        assertEquals(Offset(0f, 0f), placement.menuPivot)
        assertEquals(wideRow.center.x, placement.lifted.center.x, DELTA)
        assertEquals(wideRow.center.y, placement.lifted.center.y, DELTA)
    }

    @Test
    fun atPress_leftAndUp_nearBottomRightCorner() {
        val placement = placeContextMenuAtPress(wide, wideRow, 1f, IntSize(250, 300), Offset(1100f, 700f))

        assertEquals(IntRect(850, 400, 1100, 700), placement.menu)
        assertEquals(Offset(1f, 1f), placement.menuPivot)
    }

    // Выше окна — на всю высоту, прокручивается; раскрывается из места нажатия
    @Test
    fun atPress_tallMenu_fillsHeight() {
        val placement = placeContextMenuAtPress(wide, wideRow, 1f, IntSize(250, 900), Offset(500f, 300f))

        assertEquals(IntRect(500, 0, 750, 800), placement.menu)
        assertEquals(0.375f, placement.menuPivot.y, DELTA)
    }

    private fun assertRect(expected: Rect, actual: Rect) {
        assertEquals(expected.left, actual.left, DELTA)
        assertEquals(expected.top, actual.top, DELTA)
        assertEquals(expected.right, actual.right, DELTA)
        assertEquals(expected.bottom, actual.bottom, DELTA)
    }
}
