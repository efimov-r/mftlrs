/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_BUTTON_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Диалог, у которого содержимое во всю ширину (вкладки, списки): заголовок, content, кнопки справа.
// Цвета и форма — как у AlertDialog. Отступы по краям content ставит сам
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MftlrsDialog(
    title: String,
    onDismissRequest: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismissRequest) {
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(Modifier.padding(top = 24.dp)) {
                Text(
                    text = title,
                    modifier = Modifier.padding(start = MFTLRS_SIDE_PADDING, end = MFTLRS_SIDE_PADDING, bottom = 16.dp),
                    color = AlertDialogDefaults.titleContentColor,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Column(Modifier.weight(1f, fill = false)) { content() }
                // Не влезшая кнопка уходит на следующую строку целиком, как в AlertDialog. В Row последней
                // доставался остаток ширины, и её текст переносился по буквам
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = MFTLRS_SIDE_PADDING, end = MFTLRS_SIDE_PADDING, top = 8.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(12.dp), // AlertDialog: ButtonsCrossAxisSpacing
                ) {
                    buttons()
                }
            }
        }
    }
}
