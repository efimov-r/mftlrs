/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ERROR_TEXT_GAP = 8.dp
// Снизу — всегда, есть ли ответ системы или нет: блок не прижимается к следующей строке (владелец, 2026-12-06)
private val ERROR_TEXT_BOTTOM_PADDING = 8.dp
// Пояснения бывают в 3–5 строк — свободнее стандартных 20 sp у bodyMedium (владелец, 2026-12-06)
private val DETAILS_LINE_HEIGHT = 22.sp

// Ошибка действия на странице, а не тостом: что не вышло — крупно, цветом ошибки; под ним details — пояснения обычным
// текстом (что, скорее всего, случилось и что сделать); ниже мелко причина от системы. Создание ссылок, соединение с
// сервером. message = null — заголовок уже есть выше (строка состояния сервера на странице хранилища)
@Composable
fun MftlrsErrorText(
    message: String?,
    reason: String?,
    modifier: Modifier = Modifier,
    details: List<String> = emptyList(),
) {
    Column(
        modifier = modifier.padding(bottom = ERROR_TEXT_BOTTOM_PADDING),
        verticalArrangement = Arrangement.spacedBy(ERROR_TEXT_GAP),
    ) {
        message?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        details.forEach {
            Text(text = it, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = DETAILS_LINE_HEIGHT))
        }
        reason?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
