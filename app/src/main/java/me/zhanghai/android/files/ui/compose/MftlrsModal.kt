/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.core.graphics.Insets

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
        BasicAlertDialog(onDismissRequest = onDismissRequest) {
            Surface(
                modifier = Modifier.widthIn(min = dialogMinWidth),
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
