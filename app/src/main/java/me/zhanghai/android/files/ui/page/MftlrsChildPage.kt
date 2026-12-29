/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// Страницы поверх страницы на всю высоту («Свойства», настройки): в узком окне — тоже на всю высоту, панель не
// сжимается при переходе и не растёт с клавиатурой. В широком — wide: по содержимому (CONTENT) или, у списков, не выше
// места (BOUNDED)
fun mftlrsChildPageHeight(isWide: Boolean, wide: MftlrsPageHeight = MftlrsPageHeight.CONTENT): MftlrsPageHeight =
    if (isWide) wide else MftlrsPageHeight.FULL

// Содержимое такой страницы: в узком окне (FULL) — своя прокрутка (isScrollable; список прокручивается сам) и отступ
// под панелью навигации; в широком прокрутку и отступы даёт окно. modifier — на всю страницу, в узком окне и на пустое
// место под содержимым (удалённое хранилище касаний не принимает)
@Composable
fun MftlrsPageScope.MftlrsChildPageContent(
    modifier: Modifier = Modifier,
    isScrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (isWide) {
        Column(modifier = modifier, content = content)
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(modifier)
            .then(if (isScrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(bottom = contentPadding.calculateBottomPadding()),
        content = content,
    )
}
