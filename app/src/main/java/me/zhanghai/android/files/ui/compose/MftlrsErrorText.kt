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

// Ошибка действия на странице, а не тостом: что не вышло — крупно, цветом ошибки; под ним details — пояснения обычным
// текстом (что, скорее всего, случилось и что сделать); ниже мелко причина от системы. Создание ссылок, соединение с
// сервером
@Composable
fun MftlrsErrorText(
    message: String,
    reason: String?,
    modifier: Modifier = Modifier,
    details: List<String> = emptyList(),
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyLarge,
        )
        details.forEach {
            Text(text = it, style = MaterialTheme.typography.bodyMedium)
        }
        reason?.let {
            Text(
                text = it,
                modifier = Modifier.padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
