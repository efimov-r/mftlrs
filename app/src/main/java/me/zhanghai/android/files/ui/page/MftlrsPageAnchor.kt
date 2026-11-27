/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

// Место элемента экрана (кнопки), у которого стек показывается в широком окне: окно под ним, правым краем к нему
// (MftlrsPageContainer, параметр anchor). Свойство стека, а не страницы: страница о нём не знает. Элемент ставит
// Modifier.mftlrsPageAnchor, место обновляется при каждой раскладке (поворот, поиск сдвигает кнопку)
@Stable
class MftlrsPageAnchor {
    internal var bounds by mutableStateOf<Rect?>(null) // в координатах окна Activity; null — элемента не было
}

@Composable
fun rememberMftlrsPageAnchor(): MftlrsPageAnchor = remember { MftlrsPageAnchor() }

fun Modifier.mftlrsPageAnchor(anchor: MftlrsPageAnchor): Modifier =
    onGloballyPositioned { anchor.bounds = it.boundsInWindow() }
