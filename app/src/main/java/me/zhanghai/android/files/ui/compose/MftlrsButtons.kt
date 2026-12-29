/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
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
    MftlrsKindButton(
        onClick, MftlrsButtonKind.FILLED, modifier, enabled, shape = shape, contentPadding = contentPadding,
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
    MftlrsKindButton(
        onClick, MftlrsButtonKind.TONAL, modifier, enabled, shape = shape, contentPadding = contentPadding,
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
    MftlrsKindButton(
        onClick, MftlrsButtonKind.OUTLINED, modifier, enabled, shape = shape, contentPadding = contentPadding,
        content = content,
    )
}

// Вид кнопки с фоном или в рамке: MftlrsButton, MftlrsFilledTonalButton, MftlrsOutlinedButton (у M3 все три — Button
// с разными цветами, тенью и рамкой). DESTRUCTIVE — удаление: без фона, рамка и текст цвета error; только через роль в
// MftlrsChoice
internal enum class MftlrsButtonKind { FILLED, TONAL, OUTLINED, DESTRUCTIVE }

// Одна кнопка для всех видов. Пока окно ждёт (MftlrsButtonWork, для MftlrsChoice): workFraction от 0 до 1 — плавно
// становится workKind (форма сервера: «Добавить без проверки» → «Отменить»: цвета и рамка); isHeld и heldDepth — держит
// вид нажатой и темнеет глубже (mftlrsPressedColor)
@Composable
internal fun MftlrsKindButton(
    onClick: () -> Unit,
    kind: MftlrsButtonKind,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    workKind: MftlrsButtonKind = kind,
    workFraction: Float = 0f,
    isHeld: Boolean = false,
    heldDepth: Float = 0f,
    shape: Shape = ButtonDefaults.shape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val fraction = if (workKind == kind) 0f else workFraction
    val colors = kindColors(kind).let { if (fraction > 0f) it.mixedWith(kindColors(workKind), fraction) else it }
    val borderColor = kindBorderColor(kind, enabled).let {
        if (fraction > 0f) mix(it, kindBorderColor(workKind, enabled), fraction) else it
    }
    val border = if (borderColor.alpha > 0f) {
        BorderStroke(ButtonDefaults.outlinedButtonBorder(enabled).width, borderColor)
    } else {
        null
    }

    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = colors.copy(
            containerColor = mftlrsPressedColor(colors.containerColor, interactionSource, isHeld, heldDepth),
        ),
        elevation = when (kind) {
            MftlrsButtonKind.FILLED -> ButtonDefaults.buttonElevation()
            MftlrsButtonKind.TONAL -> ButtonDefaults.filledTonalButtonElevation()
            MftlrsButtonKind.OUTLINED, MftlrsButtonKind.DESTRUCTIVE -> null
        },
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

// Без рамки — прозрачный. Неактивная — как у обычной рамочной
@Composable
private fun kindBorderColor(kind: MftlrsButtonKind, enabled: Boolean): Color =
    when {
        kind == MftlrsButtonKind.FILLED || kind == MftlrsButtonKind.TONAL -> Color.Transparent
        kind == MftlrsButtonKind.DESTRUCTIVE && enabled -> MaterialTheme.colorScheme.error
        else ->
            (ButtonDefaults.outlinedButtonBorder(enabled).brush as? SolidColor)?.value
                ?: MaterialTheme.colorScheme.outline
    }

@Composable
private fun kindColors(kind: MftlrsButtonKind): ButtonColors =
    when (kind) {
        MftlrsButtonKind.FILLED -> ButtonDefaults.buttonColors()
        MftlrsButtonKind.TONAL -> ButtonDefaults.filledTonalButtonColors()
        MftlrsButtonKind.OUTLINED -> ButtonDefaults.outlinedButtonColors()
        MftlrsButtonKind.DESTRUCTIVE ->
            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
    }

private fun ButtonColors.mixedWith(other: ButtonColors, fraction: Float): ButtonColors =
    ButtonColors(
        containerColor = mix(containerColor, other.containerColor, fraction),
        contentColor = mix(contentColor, other.contentColor, fraction),
        disabledContainerColor = mix(disabledContainerColor, other.disabledContainerColor, fraction),
        disabledContentColor = mix(disabledContentColor, other.disabledContentColor, fraction),
    )

// Прозрачный (фон рамочной кнопки, рамка кнопки с фоном) — тот же цвет, что у другого конца: прозрачный чёрный на полпути дал бы серый
private fun mix(from: Color, to: Color, fraction: Float): Color =
    lerp(
        if (from.alpha == 0f) to.copy(alpha = 0f) else from,
        if (to.alpha == 0f) from.copy(alpha = 0f) else to,
        fraction,
    )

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
