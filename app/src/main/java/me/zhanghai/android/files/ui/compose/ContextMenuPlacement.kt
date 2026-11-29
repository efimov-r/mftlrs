/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt

// Место поднятого элемента и его меню (MftlrsContextMenuHost): lifted — элемент с учётом масштаба; menu — меню, высота
// бывает меньше нужной — тогда оно прокручивается; menuPivot — угол у элемента, из которого меню раскрывается (доли
// ширины и высоты меню)
internal data class ContextMenuPlacement(
    val lifted: Rect,
    val menu: IntRect,
    val menuPivot: Offset,
)

// Как в iOS: меню под элементом; не влезает — над ним; и так нет — элемент поднимается, чтобы меню влезло под него.
// Низкое окно — меню сбоку; нет места и там — элемент к верху, меню под ним сколько влезет (не ниже minMenuHeight, иначе
// наезжает на элемент). Поднятый элемент целиком в area. Меню — у края элемента с той половины экрана, где нажали: у
// строки списка — со стороны пальца, у плитки сетки в две колонки — со стороны её колонки. Ширина элемента не годится:
// строка в широком окне бывает уже половины окна, а плитка в две колонки — шире
internal fun placeContextMenu(
    area: IntRect, // окно без системных панелей и отступов от краёв
    source: Rect, // элемент без масштаба
    liftedScale: Float,
    menuSize: IntSize, // сколько меню нужно
    pressX: Float,
    gap: Int, // между элементом и меню
    minMenuHeight: Int,
): ContextMenuPlacement {
    val width = source.width * liftedScale
    val height = source.height * liftedScale
    val left = (source.center.x - width / 2).coerceInArea(area.left, area.right - width)
    var top = (source.center.y - height / 2).coerceInArea(area.top, area.bottom - height)
    val menuWidth = menuSize.width.coerceAtMost(area.width)
    val menuHeight = menuSize.height
    val isStart = pressX < area.center.x
    val pivotX = if (isStart) 0f else 1f

    fun alignedLeft(): Int =
        (if (isStart) left else left + width - menuWidth).roundToInt().coerceInArea(area.left, area.right - menuWidth)

    fun placement(menuLeft: Int, menuTop: Int, shownMenuHeight: Int, pivot: Offset) = ContextMenuPlacement(
        lifted = Rect(left, top, left + width, top + height),
        menu = IntRect(menuLeft, menuTop, menuLeft + menuWidth, menuTop + shownMenuHeight),
        menuPivot = pivot,
    )

    // Снизу
    if (top + height + gap + menuHeight <= area.bottom) {
        return placement(alignedLeft(), (top + height + gap).roundToInt(), menuHeight, Offset(pivotX, 0f))
    }
    // Сверху
    if (top - gap - menuHeight >= area.top) {
        return placement(alignedLeft(), (top - gap - menuHeight).roundToInt(), menuHeight, Offset(pivotX, 1f))
    }
    // Элемент выше, меню под ним
    if (height + gap + menuHeight <= area.height) {
        top = area.bottom - menuHeight - gap - height
        return placement(alignedLeft(), (top + height + gap).roundToInt(), menuHeight, Offset(pivotX, 0f))
    }
    // Сбоку: с той стороны, где есть место; есть с обеих — со стороны нажатия
    val sideHeight = min(menuHeight, area.height)
    val rightMenuLeft = (left + width + gap).roundToInt()
    val leftMenuLeft = (left - gap - menuWidth).roundToInt()
    val fitsRight = rightMenuLeft + menuWidth <= area.right
    val fitsLeft = leftMenuLeft >= area.left
    if (fitsRight || fitsLeft) {
        val isRight = if (fitsRight && fitsLeft) isStart else fitsRight
        val menuTop = top.roundToInt().coerceInArea(area.top, area.bottom - sideHeight)
        val menuLeft = if (isRight) rightMenuLeft else leftMenuLeft
        return placement(menuLeft, menuTop, sideHeight, Offset(if (isRight) 0f else 1f, 0f))
    }
    // Элемент к верху, меню под ним сколько влезет
    top = area.top.toFloat()
    val shortest = min(menuHeight, min(minMenuHeight, area.height))
    val menuTop = (top + height + gap).roundToInt().coerceAtMost(area.bottom - shortest)
    return placement(alignedLeft(), menuTop, area.bottom - menuTop, Offset(pivotX, 0f))
}

private fun Float.coerceInArea(min: Int, max: Float): Float = if (max < min) min.toFloat() else coerceIn(min.toFloat(), max)

private fun Int.coerceInArea(min: Int, max: Int): Int = if (max < min) min else coerceIn(min, max)
