/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_TRANSITION_MILLIS

// Страницы поверх «Свойств» (права, цель ссылки, разрешения APK): в узком окне — на всю высоту, как сами «Свойства»:
// панель не сжимается при переходе и не растёт с клавиатурой. В широком — wide: по содержимому (CONTENT) или, у
// списков, не выше места (BOUNDED)
internal fun filePropertiesChildPageHeight(isWide: Boolean, wide: MftlrsPageHeight = MftlrsPageHeight.CONTENT) =
    if (isWide) wide else MftlrsPageHeight.FULL

// Содержимое такой страницы: в узком окне (FULL) — своя прокрутка (isScrollable; список прокручивается сам) и отступ
// под панелью навигации; в широком прокрутку и отступы даёт окно
@Composable
internal fun MftlrsPageScope.FilePropertiesChildPageContent(
    isScrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (isWide) {
        Column(content = content)
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isScrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(bottom = contentPadding.calculateBottomPadding()),
        content = content,
    )
}

// false, пока страница выезжает: тяжёлый список собирается после сдвига, а не во время него — анимация не дёргается
@Composable
internal fun rememberIsPageTransitionFinished(): Boolean {
    var isFinished by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(PAGE_TRANSITION_MILLIS.toLong())
        isFinished = true
    }
    return isFinished
}
