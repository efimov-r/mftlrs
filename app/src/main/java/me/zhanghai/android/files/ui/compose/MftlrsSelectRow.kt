/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.page.isMftlrsWideWindow
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_POPUP_MARGIN
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

private val MENU_ITEM_PADDING = 12.dp // по бокам у пункта DropdownMenuItem M3

// Выбор одного из нескольких в строке настроек: название, под ним выбранное, справа ⌄ (при открытом меню повёрнута
// вверх); нажатие — меню под строкой, у выбранного пункта галочка, строка подсвечена, пока меню открыто. Меню в узком окне — шириной со строку без 8 dp с
// краёв (как выпадающий список M3), в широком — MFTLRS_MENU_WIDTH; текст пунктов — на линии текста строки. Меню
// закрывается выбором; тот же пункт ничего не меняет
@Composable
fun <T> MftlrsSelectRow(
    text: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }
    var rowWidth by remember { mutableIntStateOf(0) }
    val interactionSource = remember { MutableInteractionSource() }
    val isWide = LocalConfiguration.current.isMftlrsWideWindow
    val density = LocalDensity.current
    val arrowRotation by animateFloatAsState(if (isExpanded) 180f else 0f, label = "arrow") // как у MftlrsExpandable

    // Открытое меню держит строку нажатой: та же подсветка, что у нажатия, гаснет после закрытия
    if (isExpanded) {
        DisposableEffect(interactionSource) {
            val press = PressInteraction.Press(Offset.Zero)
            interactionSource.tryEmit(press)
            onDispose { interactionSource.tryEmit(PressInteraction.Release(press)) }
        }
    }

    val menuStart = if (isWide) MFTLRS_SIDE_PADDING - MENU_ITEM_PADDING else MFTLRS_POPUP_MARGIN
    val menuWidth = if (isWide) MFTLRS_MENU_WIDTH else with(density) { rowWidth.toDp() } - MFTLRS_POPUP_MARGIN * 2

    Box(modifier = Modifier.onSizeChanged { rowWidth = it.width }) {
        MftlrsTextRow(
            text = text,
            onClick = { isExpanded = true },
            supportingText = label(selected),
            supportingMaxLines = 1,
            interactionSource = interactionSource,
            trailing = {
                Icon(
                    painter = painterResource(R.drawable.expand_more_icon_control_normal_24dp),
                    contentDescription = null,
                    modifier = Modifier
                        .padding(start = MFTLRS_ICON_TEXT_GAP)
                        .rotate(arrowRotation),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        MftlrsDropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
            width = menuWidth.coerceAtLeast(0.dp),
            offset = DpOffset(menuStart, 0.dp),
        ) {
            for (option in options) {
                val isSelected = option == selected
                MftlrsDropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = {
                        isExpanded = false
                        if (!isSelected) onSelect(option)
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.check_icon_control_normal_24dp),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    contentPadding = PaddingValues(horizontal = MFTLRS_SIDE_PADDING - menuStart), // текст — как у строки
                )
            }
        }
    }
}
