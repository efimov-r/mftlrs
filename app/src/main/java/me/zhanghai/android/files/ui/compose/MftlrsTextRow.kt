/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_VERTICAL_PADDING
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Строка во всю ширину: название bodyLarge, под ним пояснение bodyMedium onSurfaceVariant (как у MftlrsSwitchRow),
// слева — leading (значок), справа — trailing; нажимается вся. Пункты настроек, строка-переход MftlrsNavigationRow,
// строка выбора MftlrsSelectRow, хранилища. otherSupportingTexts — прочие пояснения, которые строка показывает («Поиск…»
// и «Проверить сеть…»): невидимые, держат высоту самого большого — строка не прыгает при смене пояснения
@Composable
fun MftlrsTextRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    supportingMaxLines: Int = Int.MAX_VALUE,
    otherSupportingTexts: List<String> = emptyList(),
    interactionSource: MutableInteractionSource? = null, // свой — чтобы держать подсветку нажатия (MftlrsSelectRow)
    leading: (@Composable () -> Unit)? = null, // до текста — MFTLRS_ICON_TEXT_GAP
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                horizontal = MFTLRS_SIDE_PADDING,
                vertical = if (supportingText != null) MFTLRS_ROW_VERTICAL_PADDING else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(modifier = Modifier.width(MFTLRS_ICON_TEXT_GAP))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
            if (supportingText != null) {
                Box {
                    otherSupportingTexts.forEach {
                        if (it != supportingText) {
                            SupportingText(it, supportingMaxLines, Modifier.alpha(0f).clearAndSetSemantics {})
                        }
                    }
                    SupportingText(supportingText, supportingMaxLines)
                }
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun SupportingText(text: String, maxLines: Int, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium,
    )
}
