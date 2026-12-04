/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

// Ширина и форма всех меню: ⋮, меню файла (и в слое MftlrsContextMenuHost), меню крошки, меню в «Свойствах».
// Ширина — наибольшая у пунктов M3, в неё влезает ряд из четырёх значков меню файла; углы 16 dp (владелец,
// 2026-11-30; у DropdownMenu M3 — 4 dp) — shapes.large темы. Шире — только меню MftlrsSelectRow в узком окне
val MFTLRS_MENU_WIDTH = 280.dp
val MFTLRS_MENU_SHAPE: Shape
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.shapes.large

// Выпадающее меню у кнопки или места нажатия — DropdownMenu шириной MFTLRS_MENU_WIDTH, а не по содержимому
@Composable
fun MftlrsDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = MFTLRS_MENU_WIDTH,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.width(width),
        offset = offset,
        shape = MFTLRS_MENU_SHAPE,
        content = content,
    )
}

// Пункт меню: значок слева, текст; isDestructive («Удалить») — текст и значок красным. Закрывает меню вызывающий
@Composable
fun MftlrsMenuItem(
    @StringRes textRes: Int,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = if (isDestructive) {
        val errorColor = MaterialTheme.colorScheme.error
        MenuDefaults.itemColors(textColor = errorColor, leadingIconColor = errorColor)
    } else {
        MenuDefaults.itemColors()
    }

    MftlrsDropdownMenuItem(
        text = { Text(stringResource(textRes)) },
        onClick = onClick,
        modifier = modifier,
        leadingIcon = { Icon(painterResource(iconRes), contentDescription = null) },
        trailingIcon = trailingIcon,
        colors = colors,
    )
}

// Пункт меню M3 с подсветкой нажатия вместо волны (MftlrsPress.kt) — для пунктов не по образцу MftlrsMenuItem: путь
// цели ссылки, флажки прав
@Composable
fun MftlrsDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(),
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
) {
    val interactionSource = remember { MutableInteractionSource() }

    DropdownMenuItem(
        text = text,
        onClick = onClick,
        modifier = modifier.indication(interactionSource, mftlrsPressHighlight()),
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}
