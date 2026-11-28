/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.page.MftlrsPageRoot
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.ui.page.isMftlrsWideWindow
import me.zhanghai.android.files.util.getDimensionPixelSizeByAttr

// Постоянная панель мест слева в широком окне (isMftlrsWideWindow: телефон в ландшафте, планшет, раскладной) вокруг
// FileListScreen: в ней корень стека мест (NavigationPage), страницы глубже — в окне MftlrsRootPageContainer
// (FileListRoot). В узком окне — только экран: места — панель снизу того же окна
@Composable
internal fun FileListNavigation(
    stack: MftlrsPageStack, // стек мест; корень — NavigationPage
    windowInsets: Insets, // px, как у FileListScreen
    content: @Composable (windowInsets: Insets) -> Unit,
) {
    if (LocalConfiguration.current.isMftlrsWideWindow) {
        PersistentNavigation(
            stack = stack,
            windowInsets = windowInsets,
            content = content,
        )
    } else {
        content(windowInsets)
    }
}

// Панель слева во всю высоту, забирает себе левый отступ и отступы сверху и снизу, как PersistentDrawerLayout: сверху
// список обрезан у строки состояния, снизу уходит под панель навигации. От экрана отделена вертикальной чертой
@Composable
private fun PersistentNavigation(
    stack: MftlrsPageStack,
    windowInsets: Insets,
    content: @Composable (windowInsets: Insets) -> Unit,
) {
    val density = LocalDensity.current
    val (left, top, bottom) = with(density) {
        listOf(windowInsets.left.toDp(), windowInsets.top.toDp(), windowInsets.bottom.toDp())
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = sheetWidth(maxWidth, left)
        Row(modifier = Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier
                    .width(width)
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                // Сверху — под строкой состояния; снизу список прокручивается под панель навигации, как список файлов
                MftlrsPageRoot(
                    stack = stack,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = left, top = top),
                    contentPadding = PaddingValues(bottom = bottom),
                )
            }
            VerticalDivider() // 1 dp, outlineVariant
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                content(Insets.of(0, windowInsets.top, windowInsets.right, windowInsets.bottom))
            }
        }
    }
}

// NavigationRecyclerView.onMeasure: ширина экрана минус ?actionBarSize, но не больше navigation_max_width
@Composable
private fun sheetWidth(maxWidth: Dp, insetLeft: Dp): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current
    val actionBarSize = remember(context, density) {
        with(density) { context.getDimensionPixelSizeByAttr(androidx.appcompat.R.attr.actionBarSize).toDp() }
    }
    return (maxWidth - actionBarSize).coerceIn(0.dp, insetLeft + dimensionResource(R.dimen.navigation_max_width))
}
