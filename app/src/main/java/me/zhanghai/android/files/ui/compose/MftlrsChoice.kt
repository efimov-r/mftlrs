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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_BUTTON_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Вопрос с выбором действия — содержимое страницы (ui/page/MftlrsPage): необязательное content (флажок, поля, текст) и
// кнопки столбцом во всю ширину, а при buttonsInRow — в ряд справа (широкое окно: ниже и шире). Заголовок — в шапке
// окна, прокрутка всей страницы — у окна; у страницы BOUNDED content получает место под кнопками. Вид кнопки задаёт роль, а не вызывающий: так все такие вопросы меняются в
// одном месте
@Composable
fun MftlrsChoice(
    buttons: List<MftlrsChoiceButton>,
    buttonsInRow: Boolean = false,
    horizontalPadding: Dp = MFTLRS_SIDE_PADDING, // внутри карточки — её отступ
    content: @Composable ColumnScope.() -> Unit = {},
) {
    // Пустое content места не занимает: кнопки сразу под шапкой
    Layout(
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            if (buttonsInRow) {
                // Как у диалогов: главная — справа, отмена — слева от неё
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP),
                ) {
                    buttons.asReversed().forEach { ChoiceButton(it, Modifier) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP)) {
                    buttons.forEach { ChoiceButton(it, Modifier.fillMaxWidth()) }
                }
            }
        },
        modifier = Modifier.padding(horizontal = horizontalPadding),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val buttonsPlaceable = measurables[1].measure(Constraints(minWidth = width, maxWidth = width))
        val contentGap = if (buttonsInRow) 16.dp.roundToPx() else 8.dp.roundToPx()
        // Место ограничено (MftlrsPageHeight.BOUNDED) — content достаётся остаток под кнопками: длинная часть в
        // weight(1f, fill = false) сжимается и прокручивается, кнопки на месте. В прокрутке окна (CONTENT) — без предела
        val contentMaxHeight = if (constraints.hasBoundedHeight) {
            (constraints.maxHeight - buttonsPlaceable.height - contentGap).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val contentPlaceable =
            measurables[0].measure(Constraints(minWidth = width, maxWidth = width, maxHeight = contentMaxHeight))
        val gap = if (contentPlaceable.height == 0) 0 else contentGap
        val buttonsY = contentPlaceable.height + gap

        layout(width, buttonsY + buttonsPlaceable.height) {
            contentPlaceable.place(0, 0)
            buttonsPlaceable.place(0, buttonsY)
        }
    }
}

@Composable
private fun ChoiceButton(button: MftlrsChoiceButton, modifier: Modifier) {
    val onClick = button.onClick ?: {}
    val enabled = button.onClick != null
    when (button.role) {
        MftlrsChoiceRole.PRIMARY -> MftlrsButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            Text(button.text)
        }
        MftlrsChoiceRole.SECONDARY -> MftlrsFilledTonalButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            Text(button.text)
        }
        MftlrsChoiceRole.CANCEL -> MftlrsOutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled) {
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
    PRIMARY, // MftlrsButton
    SECONDARY, // MftlrsFilledTonalButton
    CANCEL, // MftlrsOutlinedButton
}
