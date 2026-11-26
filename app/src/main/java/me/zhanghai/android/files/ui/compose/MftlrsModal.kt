/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.Insets

// Ширина окна по центру с полями и кнопками в ряд (dialogMinWidth) — наибольшая ширина BasicAlertDialog
val MFTLRS_DIALOG_WIDTH = 560.dp

// Модальное окно по ширине: узкое окно — MftlrsBottomSheet снизу, широкое — диалог по центру (своё окно,
// затемняет всё). Содержимое одно на оба вида и выглядит одинаково: отступы по бокам и снизу ставит само,
// сверху — контейнер (ручка панели или 24 dp диалога). Флаг visible — один на оба: при смене ширины окно
// переезжает, а не закрывается
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MftlrsModal(
    visible: Boolean,
    isWide: Boolean,
    onDismissRequest: () -> Unit,
    windowInsets: Insets, // px, для нижней панели
    dialogMinWidth: Dp = 0.dp, // широкое окно: иначе диалог по ширине содержимого — с длинным текстом узкий
    content: @Composable ColumnScope.() -> Unit,
) {
    MftlrsBottomSheet(
        visible = visible && !isWide,
        onDismissRequest = onDismissRequest,
        windowInsets = windowInsets,
        content = content,
    )
    if (visible && isWide) {
        BasicAlertDialog(
            onDismissRequest = onDismissRequest,
            // Окно диалога системы в альбомной ориентации телефона — ~320 dp и не шире: dialogMinWidth без этого не
            // действует. Широкое окно — и во всю высоту экрана, а не между строкой состояния и панелью навигации:
            // на телефоне в альбомной ориентации иначе не влезают поля с ошибкой
            properties = DialogProperties(
                usePlatformDefaultWidth = dialogMinWidth == 0.dp,
                decorFitsSystemWindows = dialogMinWidth == 0.dp,
            ),
        ) {
            // Окно во весь экран само над клавиатурой не сдвигается: отступ снизу на её высоту — окно по центру места
            // над ней. Размер окна при этом не меняется, петли «клавиатура ↔ окно» нет (gotchas.md)
            val imeModifier = if (dialogMinWidth == 0.dp) Modifier else Modifier.imePadding()
            Surface(
                modifier = imeModifier.widthIn(min = dialogMinWidth),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer, // как у MftlrsBottomSheet
            ) {
                Column(
                    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                    content = content,
                )
            }
        }
    }
}
