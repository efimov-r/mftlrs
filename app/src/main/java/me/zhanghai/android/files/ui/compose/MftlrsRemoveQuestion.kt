/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

// Вопрос об удалении одного (хранилище, закладка, картинка) — содержимое страницы: что удаляем (name), где оно (location:
// путь, адрес), что при этом останется или пропадёт (note), красная кнопка removeText и «Отмена». Файлы главного экрана —
// списком, у них своя страница (DeletePage)
@Composable
fun MftlrsRemoveQuestion(
    name: String,
    location: String?,
    note: String,
    removeText: String,
    buttonsInRow: Boolean,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(removeText, MftlrsChoiceRole.DESTRUCTIVE, onRemove),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Column {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            if (location != null) {
                Text(
                    text = location,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(
            text = note,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
