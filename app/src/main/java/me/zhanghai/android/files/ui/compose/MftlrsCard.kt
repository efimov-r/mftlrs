/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

// Карточка в рамке — только эта обёртка, не OutlinedCard / Card M3 напрямую: вид меняется в одном месте. Вид — M3 по
// умолчанию (shapes.medium, фон surface, рамка 1 dp outlineVariant), без тени. onClick — карточка нажимается целиком,
// фон темнеет (mftlrsPressedColor, как у кнопок); null — не нажимается
@Composable
fun MftlrsCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick == null) {
        OutlinedCard(modifier = modifier, content = content)
        return
    }
    val interactionSource = remember { MutableInteractionSource() }
    val colors = CardDefaults.outlinedCardColors()
    OutlinedCard(
        onClick = onClick,
        modifier = modifier,
        colors = colors.copy(containerColor = mftlrsPressedColor(colors.containerColor, interactionSource)),
        interactionSource = interactionSource,
        content = content,
    )
}
