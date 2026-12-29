/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

// Какие записи стека в каком слое окна. Широкое окно — все в одном (window: диалог или окно у кнопки). Узкое — панель
// снизу (sheet) и диалог по центру над ней (window): в диалоге — страницы isCentered на верху стека, под ним — что было
// до них. Панель под вопросом остаётся, только если она на всю высоту (страница хранилища): диалог целиком на ней.
// Невысокая (правка закладки) торчала бы из-под него — на время вопроса уходит с экрана (isSheetHidden), а запись
// остаётся в стеке, и введённое цело. Весь экран (isFullScreen) — слои узкого окна при любой ширине, на месте панели —
// экран: он вопросом не закрыт целиком, прятать нечего
internal class PageLayers(
    val sheet: List<MftlrsPageEntry>,
    val window: List<MftlrsPageEntry>,
    val isSheetHidden: Boolean = false,
) {
    val windowTopId: Long?
        get() = window.lastOrNull()?.id

    // null — и когда панель под диалогом: пока её не видно целиком, нажатий и фокуса у неё нет
    val sheetTopId: Long?
        get() = if (window.isEmpty()) sheet.lastOrNull()?.id else null
}

internal fun pageLayers(
    entries: List<MftlrsPageEntry>,
    isWide: Boolean,
    isFullScreen: Boolean = false,
): PageLayers {
    if (isWide && !isFullScreen) return PageLayers(sheet = emptyList(), window = entries)

    val centered = entries.takeLastWhile { it.page.isCentered }
    val below = entries.dropLast(centered.size)
    val isSheetHidden = !isFullScreen && centered.isNotEmpty() && below.isNotEmpty() &&
        below.last().page.height(isWide = false) != MftlrsPageHeight.FULL
    return PageLayers(sheet = below, window = centered, isSheetHidden = isSheetHidden)
}
