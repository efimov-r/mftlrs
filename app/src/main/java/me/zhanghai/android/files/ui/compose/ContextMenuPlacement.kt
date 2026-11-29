/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt

// Место поднятого элемента и его меню (MftlrsContextMenuHost): lifted — элемент с учётом масштаба; menu — меню, высота
// бывает меньше нужной — тогда оно прокручивается; menuPivot — точка, из которой меню раскрывается (доли ширины и высоты
// меню)
internal data class ContextMenuPlacement(
    val lifted: Rect,
    val menu: IntRect,
    val menuPivot: Offset,
)

// Узкое окно, как в iOS: меню под элементом; не влезает — над ним; и так нет — элемент поднимается (и уменьшается, не
// меньше minScale), чтобы меню влезло под него; нет места и так — элемент к верху наименьшим, меню под ним сколько
// влезет (не ниже minMenuHeight, иначе наезжает на элемент). Поднятый элемент целиком в area. Меню — от левого края
// элемента (isMenuAtStart, строка списка) или у края с той половины экрана, где нажали (плитка сетки — со стороны её
// колонки). Строку от плитки по ширине не отличить: строка в широком окне бывает уже половины окна, плитка — шире
internal fun placeContextMenu(
    area: IntRect, // окно без системных панелей и отступов от краёв
    source: Rect, // элемент без масштаба
    liftedScale: Float,
    minScale: Float, // меньше не уменьшается; не меньше liftedScale — не уменьшается совсем
    menuSize: IntSize, // сколько меню нужно
    pressX: Float,
    isMenuAtStart: Boolean,
    gap: Int, // между элементом и меню
    minMenuHeight: Int,
): ContextMenuPlacement {
    val menuWidth = menuSize.width.coerceAtMost(area.width)
    val menuHeight = menuSize.height
    val isStart = isMenuAtStart || pressX < area.center.x
    val smallestScale = min(minScale, liftedScale)

    fun placement(scale: Float, top: Float, menuTop: Int, shownMenuHeight: Int, pivotY: Float): ContextMenuPlacement {
        val width = source.width * scale
        val left = (source.center.x - width / 2).coerceInArea(area.left, area.right - width)
        val menuLeft = (if (isStart) left else left + width - menuWidth).roundToInt()
            .coerceInArea(area.left, area.right - menuWidth)
        return ContextMenuPlacement(
            lifted = Rect(left, top, left + width, top + source.height * scale),
            menu = IntRect(menuLeft, menuTop, menuLeft + menuWidth, menuTop + shownMenuHeight),
            menuPivot = Offset(if (isStart) 0f else 1f, pivotY),
        )
    }

    val height = source.height * liftedScale
    val top = (source.center.y - height / 2).coerceInArea(area.top, area.bottom - height)
    // Снизу
    if (top + height + gap + menuHeight <= area.bottom) {
        return placement(liftedScale, top, (top + height + gap).roundToInt(), menuHeight, 0f)
    }
    // Сверху
    if (top - gap - menuHeight >= area.top) {
        return placement(liftedScale, top, (top - gap - menuHeight).roundToInt(), menuHeight, 1f)
    }
    // Элемент выше, при нужде меньше, меню под ним
    val fitScale = min(liftedScale, (area.height - gap - menuHeight) / source.height)
    if (fitScale >= smallestScale) {
        val fitHeight = source.height * fitScale
        val fitTop = area.bottom - menuHeight - gap - fitHeight
        return placement(fitScale, fitTop, (fitTop + fitHeight + gap).roundToInt(), menuHeight, 0f)
    }
    // Элемент к верху, наименьший, меню под ним сколько влезет
    val shortest = min(menuHeight, min(minMenuHeight, area.height))
    val menuTop = (area.top + source.height * smallestScale + gap).roundToInt().coerceAtMost(area.bottom - shortest)
    return placement(smallestScale, area.top.toFloat(), menuTop, area.bottom - menuTop, 0f)
}

// Широкое окно, как в Windows: элемент поднимается на месте, меню — углом у места нажатия: вправо и вниз; не влезает —
// влево или вверх; не влезает ни вверх, ни вниз — сдвинуто в окно, выше окна — прокручивается
internal fun placeContextMenuAtPress(
    area: IntRect,
    source: Rect,
    liftedScale: Float,
    menuSize: IntSize,
    press: Offset, // в координатах слоя
): ContextMenuPlacement {
    val width = source.width * liftedScale
    val height = source.height * liftedScale
    val menuWidth = menuSize.width.coerceAtMost(area.width)
    val menuHeight = menuSize.height.coerceAtMost(area.height)
    val x = press.x.roundToInt()
    val y = press.y.roundToInt()
    val menuLeft = (if (x + menuWidth <= area.right) x else x - menuWidth).coerceInArea(area.left, area.right - menuWidth)
    val menuTop = when {
        y + menuHeight <= area.bottom -> y
        y - menuHeight >= area.top -> y - menuHeight
        else -> y.coerceInArea(area.top, area.bottom - menuHeight)
    }
    return ContextMenuPlacement(
        lifted = Rect(Offset(source.center.x - width / 2, source.center.y - height / 2), Size(width, height)),
        menu = IntRect(menuLeft, menuTop, menuLeft + menuWidth, menuTop + menuHeight),
        menuPivot = Offset(fraction(x - menuLeft, menuWidth), fraction(y - menuTop, menuHeight)),
    )
}

private fun fraction(part: Int, whole: Int): Float = if (whole > 0) (part.toFloat() / whole).coerceIn(0f, 1f) else 0f

private fun Float.coerceInArea(min: Int, max: Float): Float = if (max < min) min.toFloat() else coerceIn(min.toFloat(), max)

private fun Int.coerceInArea(min: Int, max: Int): Int = if (max < min) min else coerceIn(min, max)
