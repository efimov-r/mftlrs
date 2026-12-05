/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

private val MIN_FONT_SIZE = 11.sp

// Выбор одного из нескольких — ряд сегментов во всю ширину. Галочка — только в ряду из двух (правило владельца,
// compose.md): из двух без неё не видно, какой выбран; от трёх выбранный виден по заливке, а галочка отняла бы место у
// текста. Длинный текст уменьшается до MIN_FONT_SIZE, дальше — многоточие. Нажатый сегмент темнеет (MftlrsPress.kt).
// Отступы по бокам ставит вызывающий; isEnabled = false — пока идёт соединение в форме сервера
@Composable
fun <T> MftlrsSegmentedRow(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
) {
    val hasCheckmark = options.size <= 2
    val colors = SegmentedButtonDefaults.colors()

    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            val isSelected = option == selected
            val interactionSource = remember { MutableInteractionSource() }
            SegmentedButton(
                selected = isSelected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                enabled = isEnabled,
                colors = colors.copy(
                    activeContainerColor = mftlrsPressedColor(colors.activeContainerColor, interactionSource),
                    inactiveContainerColor = mftlrsPressedColor(colors.inactiveContainerColor, interactionSource),
                ),
                interactionSource = interactionSource,
                icon = if (hasCheckmark) {
                    { SegmentedButtonDefaults.Icon(isSelected) }
                } else {
                    {}
                },
            ) {
                Text(
                    text = label(option),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = MIN_FONT_SIZE,
                        maxFontSize = MaterialTheme.typography.labelLarge.fontSize,
                    ),
                )
            }
        }
    }
}
