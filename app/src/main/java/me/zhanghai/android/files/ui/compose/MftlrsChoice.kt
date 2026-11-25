/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp

// Вопрос с выбором действия — содержимое MftlrsModal: заголовок, необязательное content (флажок, поля) и кнопки
// столбцом во всю ширину, а при buttonsInRow — в ряд справа (широкое окно: ниже и шире). Вид кнопки задаёт роль, а
// не вызывающий: так все такие вопросы меняются в одном месте. Не влезло по высоте — прокручивается content, заголовок
// и кнопки остаются на месте
@Composable
fun MftlrsChoice(
    title: String,
    buttons: List<MftlrsChoiceButton>,
    buttonsInRow: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        ChoiceContent(modifier = Modifier.weight(1f, fill = false), content = content)
        if (buttonsInRow) {
            // Как у диалогов: главная — справа, отмена — слева от неё
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                buttons.asReversed().forEach { ChoiceButton(it, Modifier) }
            }
        } else {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                buttons.forEach { ChoiceButton(it, Modifier.fillMaxWidth()) }
            }
        }
    }
}

// content с отступом 8 dp сверху, прокручивается, если не влезает; пустое — без отступа: у вопроса без флажка между
// заголовком и кнопками прежние 16 dp
@Composable
private fun ChoiceContent(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Layout(
        content = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val maxHeight = if (constraints.hasBoundedHeight) {
            (constraints.maxHeight - gap).coerceAtLeast(0)
        } else {
            constraints.maxHeight
        }
        val placeable = measurables.single().measure(constraints.copy(minHeight = 0, maxHeight = maxHeight))
        if (placeable.height == 0) {
            layout(placeable.width, 0) {}
        } else {
            layout(placeable.width, placeable.height + gap) { placeable.place(0, gap) }
        }
    }
}

@Composable
private fun ChoiceButton(button: MftlrsChoiceButton, modifier: Modifier) {
    val onClick = button.onClick ?: {}
    val enabled = button.onClick != null
    when (button.role) {
        MftlrsChoiceRole.PRIMARY -> Button(onClick = onClick, modifier = modifier, enabled = enabled) {
            Text(button.text)
        }
        MftlrsChoiceRole.SECONDARY -> FilledTonalButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            Text(button.text)
        }
        MftlrsChoiceRole.CANCEL -> OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            Text(button.text)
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
