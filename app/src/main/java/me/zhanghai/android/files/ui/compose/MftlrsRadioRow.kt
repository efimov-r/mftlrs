/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_VERTICAL_PADDING
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Пара к MftlrsCheckboxRow: радио с подписью во всю ширину, нажимается вся строка (выбор из длинного списка на
// странице — кодировка имён в архивах). supportingText — под подписью, bodyMedium onSurfaceVariant, как у MftlrsTextRow
@Composable
fun MftlrsRadioRow(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    supportingText: String? = null,
    supportingMaxLines: Int = Int.MAX_VALUE,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(
                horizontal = MFTLRS_SIDE_PADDING,
                vertical = if (supportingText != null) MFTLRS_ROW_VERTICAL_PADDING else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Column(modifier = Modifier.padding(start = MFTLRS_ICON_TEXT_GAP)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
            if (supportingText != null) {
                Text(
                    text = supportingText,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = supportingMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
