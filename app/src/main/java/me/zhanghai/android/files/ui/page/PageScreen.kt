/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.core.graphics.Insets
import me.zhanghai.android.files.ui.compose.PressGuard
import me.zhanghai.android.files.ui.compose.guardPresses

// Весь экран — контейнер стека у Activity, которая целиком из страниц (SettingsActivity). Фон непрозрачный, до краёв
// экрана; отступы сверху и по бокам — здесь, снизу — у содержимого, как у панели снизу (PageSheet). Появление и уход —
// анимация самой Activity: стек закрыт, а последняя страница остаётся на экране, пока Activity уходит. «Назад» — onBack,
// если есть куда (hasBack); с первой страницы — система: закрывает Activity со своей анимацией жеста
@Composable
internal fun PageScreen(
    hasBack: Boolean,
    pressGuard: PressGuard,
    onBack: () -> Unit,
    windowInsets: Insets, // px: сверху — строка состояния, по бокам — панели и вырез; низ — у содержимого
    content: @Composable () -> Unit,
) {
    BackHandler(enabled = hasBack, onBack = onBack)

    val (left, top, right) = with(LocalDensity.current) {
        listOf(windowInsets.left.toDp(), windowInsets.top.toDp(), windowInsets.right.toDp())
    }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .guardPresses(pressGuard),
        color = MaterialTheme.colorScheme.surfaceContainer, // как у панели снизу
    ) {
        Box(modifier = Modifier.absolutePadding(left = left, top = top, right = right)) { content() }
    }
}
