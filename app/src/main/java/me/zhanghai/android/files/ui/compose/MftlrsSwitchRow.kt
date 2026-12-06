/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_VERTICAL_PADDING
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Переключатель с подписью во всю ширину, нажимается вся строка; пара к MftlrsCheckboxRow. Текст слева, переключатель
// справа; supportingText — вторая строка мельче (пояснение, как у настроек). horizontalPadding — MFTLRS_SIDE_PADDING;
// 0 — если отступы уже есть у родителя
@Composable
fun MftlrsSwitchRow(
    text: String,
    isChecked: Boolean,
    supportingText: String? = null,
    isEnabled: Boolean = true,
    horizontalPadding: Dp = MFTLRS_SIDE_PADDING,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val alpha = if (isEnabled) 1f else MFTLRS_DISABLED_ALPHA

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .toggleable(value = isChecked, enabled = isEnabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(
                horizontal = horizontalPadding,
                vertical = if (supportingText != null) MFTLRS_ROW_VERTICAL_PADDING else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MFTLRS_ICON_TEXT_GAP),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                color = colorScheme.onSurface.copy(alpha = alpha),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (supportingText != null) {
                Text(
                    text = supportingText,
                    color = colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Switch(checked = isChecked, onCheckedChange = null, enabled = isEnabled)
    }
}
