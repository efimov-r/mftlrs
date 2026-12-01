/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val SELECTED_BORDER_WIDTH = 2.dp

// Карточка в рамке — только эта обёртка, не OutlinedCard / Card M3 напрямую: вид меняется в одном месте. Вид — M3 по
// умолчанию (shapes.medium, фон surface, рамка 1 dp outlineVariant), без тени. onClick — карточка нажимается целиком,
// фон темнеет (mftlrsPressedColor, как у кнопок); null — не нажимается. isSelected — выбранный вариант из нескольких:
// рамка 2 dp primary, фон secondaryContainer
@Composable
fun MftlrsCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    isSelected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.outlinedCardColors()
    val containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else colors.containerColor
    val border = if (isSelected) {
        BorderStroke(SELECTED_BORDER_WIDTH, MaterialTheme.colorScheme.primary)
    } else {
        CardDefaults.outlinedCardBorder()
    }
    if (onClick == null) {
        OutlinedCard(
            modifier = modifier,
            colors = colors.copy(containerColor = containerColor),
            border = border,
            content = content,
        )
        return
    }
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedCard(
        onClick = onClick,
        modifier = modifier,
        colors = colors.copy(containerColor = mftlrsPressedColor(containerColor, interactionSource)),
        border = border,
        interactionSource = interactionSource,
        content = content,
    )
}
