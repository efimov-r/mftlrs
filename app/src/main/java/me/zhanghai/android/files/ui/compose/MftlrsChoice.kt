/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Вопрос с выбором действия — содержимое MftlrsModal: заголовок, необязательное content (флажок) и кнопки
// столбцом во всю ширину. Вид кнопки задаёт роль, а не вызывающий: так все такие вопросы меняются в одном месте
@Composable
fun MftlrsChoice(
    title: String,
    buttons: List<MftlrsChoiceButton>,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        content()
        buttons.forEach { button ->
            val modifier = Modifier.fillMaxWidth()
            val onClick = button.onClick ?: {}
            val enabled = button.onClick != null
            when (button.role) {
                MftlrsChoiceRole.PRIMARY -> Button(onClick = onClick, modifier = modifier, enabled = enabled) {
                    Text(button.text)
                }
                MftlrsChoiceRole.SECONDARY ->
                    FilledTonalButton(onClick = onClick, modifier = modifier, enabled = enabled) {
                        Text(button.text)
                    }
                MftlrsChoiceRole.CANCEL -> OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled) {
                    Text(button.text)
                }
            }
        }
    }
}

class MftlrsChoiceButton(
    val text: String,
    val role: MftlrsChoiceRole,
    val onClick: (() -> Unit)?, // null — кнопка неактивна
)

enum class MftlrsChoiceRole {
    PRIMARY, // Button
    SECONDARY, // FilledTonalButton
    CANCEL, // OutlinedButton
}
