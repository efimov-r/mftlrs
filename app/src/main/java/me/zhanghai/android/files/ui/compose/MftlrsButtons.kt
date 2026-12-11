/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

// Кнопки M3 с откликом mftlrs вместо волны (MftlrsPress.kt). Кнопки с фоном или в рамке — фон темнеет, текстовая и
// значки — бледнеют. В приложении — только они, не кнопки M3 напрямую: у тех отклика нет совсем (волну выключает
// MftlrsTheme)

@Composable
fun MftlrsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = pressedColors(ButtonDefaults.buttonColors(), interactionSource),
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

@Composable
fun MftlrsFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = pressedColors(ButtonDefaults.filledTonalButtonColors(), interactionSource),
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

@Composable
fun MftlrsOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = pressedColors(ButtonDefaults.outlinedButtonColors(), interactionSource),
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

// Кнопка-значок. label — название: его читает TalkBack (на самой кнопке: у неактивной описание значка не сливается
// в её узел) и показывает подсказка (MftlrsTooltip); у значка внутри contentDescription = null. modifier — у самой
// кнопки, подсказка вокруг неё: align и weight родителя до кнопки не дойдут — обернуть в Box
@Composable
fun MftlrsIconButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    MftlrsTooltip(label) {
        IconButton(
            onClick = onClick,
            modifier = modifier
                .semantics { contentDescription = label }
                .indication(interactionSource, mftlrsPressFade()),
            enabled = enabled,
            colors = colors,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

// Переключатель-значок; при нажатии бледнеет целиком. Включённый в mftlrs — без фона: свой значок цвета primary.
// label — как у MftlrsIconButton
@Composable
fun MftlrsIconToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconToggleButtonColors = IconButtonDefaults.iconToggleButtonColors(),
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    MftlrsTooltip(label) {
        IconToggleButton(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier
                .semantics { contentDescription = label }
                .indication(interactionSource, mftlrsPressFade()),
            enabled = enabled,
            colors = colors,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

@Composable
private fun pressedColors(colors: ButtonColors, interactionSource: MutableInteractionSource): ButtonColors =
    colors.copy(containerColor = mftlrsPressedColor(colors.containerColor, interactionSource))
