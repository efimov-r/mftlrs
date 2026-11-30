/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

// Ширина и форма всех меню: ⋮, меню файла (и в слое MftlrsContextMenuHost), меню крошки, меню в «Свойствах».
// Ширина — наибольшая у пунктов M3, в неё влезает ряд из трёх кнопок с подписями меню файла; углы 16 dp (владелец,
// 2026-11-30; у DropdownMenu M3 — 4 dp)
val MFTLRS_MENU_WIDTH = 280.dp
val MFTLRS_MENU_SHAPE = RoundedCornerShape(16.dp)

// Выпадающее меню у кнопки или места нажатия — DropdownMenu шириной MFTLRS_MENU_WIDTH, а не по содержимому
@Composable
fun MftlrsDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.width(MFTLRS_MENU_WIDTH),
        shape = MFTLRS_MENU_SHAPE,
        content = content,
    )
}

// Пункт меню: значок слева (null — без значка: меню крошки, пока его не продумали), текст; isDestructive («Удалить») —
// текст и значок красным. Закрывает меню вызывающий
@Composable
fun MftlrsMenuItem(
    @StringRes textRes: Int,
    @DrawableRes iconRes: Int?,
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

    DropdownMenuItem(
        text = { Text(stringResource(textRes)) },
        onClick = onClick,
        modifier = modifier,
        leadingIcon = iconRes?.let { { Icon(painterResource(it), contentDescription = null) } },
        trailingIcon = trailingIcon,
        colors = colors,
    )
}
