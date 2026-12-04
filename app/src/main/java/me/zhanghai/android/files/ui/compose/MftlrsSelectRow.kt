/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Выбор одного из нескольких в строке настроек: название, под ним выбранное; нажатие — меню под строкой, у выбранного
// пункта галочка. Меню закрывается выбором; тот же пункт ничего не меняет
@Composable
fun <T> MftlrsSelectRow(
    text: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }

    Box {
        MftlrsTextRow(
            text = text,
            onClick = { isExpanded = true },
            supportingText = label(selected),
            supportingMaxLines = 1,
        )
        MftlrsDropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
            offset = DpOffset(MFTLRS_SIDE_PADDING - 12.dp, 0.dp), // текст пунктов — на линии текста строки
        ) {
            for (option in options) {
                val isSelected = option == selected
                MftlrsDropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = {
                        isExpanded = false
                        if (!isSelected) onSelect(option)
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.check_icon_control_normal_24dp),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
