/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_BUTTON_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Вопрос с выбором действия — содержимое страницы (ui/page/MftlrsPage): необязательное content (флажок, поля, текст) и
// кнопки столбцом во всю ширину, а при buttonsInRow — в ряд справа (широкое окно: ниже и шире). Заголовок — в шапке
// окна, прокрутка всей страницы — у окна; у страницы BOUNDED content получает место под кнопками. Вид кнопки задаёт роль, а не вызывающий: так все такие вопросы меняются в
// одном месте. work — окно ждёт результата нажатия (MftlrsButtonWork): работу показывает главная кнопка (PRIMARY),
// нажатий она тем временем не принимает; кнопка с whileWorking плавно становится той; остальные — как всегда.
// isCancelApart — в ряду «Отмена» отдельно, у левого края: она не закрывает вопрос, а прерывает всю операцию
@Composable
fun MftlrsChoice(
    buttons: List<MftlrsChoiceButton>,
    buttonsInRow: Boolean = false,
    isCancelApart: Boolean = false,
    work: MftlrsButtonWork = MftlrsButtonWork.IDLE,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    // Пустое content места не занимает: кнопки сразу под шапкой
    Layout(
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            if (buttonsInRow && isCancelApart) {
                val (cancelButtons, otherButtons) = buttons.partition { it.role == MftlrsChoiceRole.CANCEL }
                ButtonRow(modifier = Modifier.fillMaxWidth()) {
                    cancelButtons.forEach { ChoiceButton(it, work, Modifier) }
                    Spacer(modifier = Modifier.weight(1f))
                    // Не влезли рядом с «Отменой» — на следующую строку уходят вместе
                    ButtonRow {
                        otherButtons.asReversed().forEach { ChoiceButton(it, work, Modifier) }
                    }
                }
            } else if (buttonsInRow) {
                // Как у диалогов: главная — справа, отмена — слева от неё
                ButtonRow(modifier = Modifier.fillMaxWidth()) {
                    buttons.asReversed().forEach { ChoiceButton(it, work, Modifier) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP)) {
                    buttons.forEach { ChoiceButton(it, work, Modifier.fillMaxWidth()) }
                }
            }
        },
        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING),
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
private fun ButtonRow(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP),
        content = content,
    )
}

// Главная кнопка, пока окно ждёт, — нажатая, темнеет глубже, текст сменяется крутилкой, нажатий не принимает; кнопка с
// whileWorking — плавно та (вид, текст) и её действие. Вид — одна MftlrsKindButton: место в композиции не меняется
@Composable
private fun ChoiceButton(button: MftlrsChoiceButton, work: MftlrsButtonWork, modifier: Modifier) {
    val whileWorking = button.whileWorking
    val isWorkButton = button.role == MftlrsChoiceRole.PRIMARY && whileWorking == null
    val buttonWork = if (isWorkButton || whileWorking != null) work else MftlrsButtonWork.IDLE
    val onClick = when {
        !buttonWork.isBusy -> button.onClick
        whileWorking != null -> whileWorking.onClick
        else -> ({})
    }
    MftlrsKindButton(
        onClick = onClick ?: {},
        kind = button.role.kind,
        modifier = modifier,
        enabled = onClick != null,
        workKind = whileWorking?.role?.kind ?: button.role.kind,
        workFraction = if (whileWorking != null) buttonWork.progress else 0f,
        isHeld = isWorkButton && buttonWork.isBusy,
        heldDepth = if (isWorkButton) buttonWork.progress else 0f,
    ) {
        MftlrsButtonLabel(
            text = button.text,
            otherTexts = button.otherTexts + whileWorking?.otherTexts.orEmpty(),
            work = buttonWork,
            workText = whileWorking?.text,
        )
    }
}

private val MftlrsChoiceRole.kind: MftlrsButtonKind
    get() = when (this) {
        MftlrsChoiceRole.PRIMARY -> MftlrsButtonKind.FILLED
        MftlrsChoiceRole.SECONDARY -> MftlrsButtonKind.TONAL
        MftlrsChoiceRole.CANCEL -> MftlrsButtonKind.OUTLINED
        MftlrsChoiceRole.DESTRUCTIVE -> MftlrsButtonKind.DESTRUCTIVE
    }

// Кнопка, которая в окне меняет текст («Создать» и «Повторить»), — otherTexts: её прочие тексты, размер кнопки — по
// самому большому (MftlrsButtonLabel). Тексты, а не прочие состояния целиком: что показать, решает окно по своему
// состоянию, кнопке от других состояний нужен только размер. whileWorking — пока окно ждёт (MftlrsChoice.work), кнопка
// плавно становится этой: вид, текст и действие (форма сервера: «Добавить без проверки» → «Отменить»)
class MftlrsChoiceButton(
    val text: String,
    val role: MftlrsChoiceRole,
    val onClick: (() -> Unit)?, // null — кнопка неактивна
    val otherTexts: List<String> = emptyList(),
    val whileWorking: MftlrsChoiceButton? = null,
)

enum class MftlrsChoiceRole {
    PRIMARY, // MftlrsButton
    SECONDARY, // MftlrsFilledTonalButton
    CANCEL, // MftlrsOutlinedButton
    DESTRUCTIVE, // удаление: красные рамка и текст, без фона (владелец, 2026-12-29); работу (work) не показывает
}
