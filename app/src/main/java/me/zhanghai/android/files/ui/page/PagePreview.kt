/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MftlrsTheme

// Панель снизу — телефон в вертикальной ориентации
internal val PAGE_PREVIEW_SHEET_WIDTH = 360.dp

// Место страницы FULL в превью: у превью высота не ограничена, а список и fillMaxSize без неё падают
internal val PAGE_PREVIEW_FULL_HEIGHT = 640.dp

// Превью страницы в панели снизу или в диалоге
@Composable
internal fun PagePreview(
    title: String?,
    isDialog: Boolean,
    width: Dp = if (isDialog) MFTLRS_DIALOG_WIDTH else PAGE_PREVIEW_SHEET_WIDTH, // диалог — MftlrsPage.dialogWidth
    hasBack: Boolean = false,
    hasCancel: Boolean = false, // MftlrsPage.hasCancel
    content: @Composable () -> Unit,
) {
    PagePreview(
        title = title,
        frame = if (isDialog) PageFrame.DIALOG else PageFrame.SHEET,
        width = width,
        hasBack = hasBack,
        hasCancel = hasCancel,
        content = content,
    )
}

// Превью страницы в виде окна, без стека и анимаций: фон, ручка панели или отступ окна, шапка (PageHeader), отступ
// снизу — как у MftlrsPageContainer. В content — XxxPageContent страницы: сама страница (Content()) в превью не
// работает — ей нужны экран, хранилище записи и пути java8.nio. Тема — по uiMode превью (@PreviewLightDark)
@OptIn(ExperimentalMaterial3Api::class) // DragHandle
@Composable
internal fun PagePreview(
    title: String?,
    frame: PageFrame,
    width: Dp, // панель — PAGE_PREVIEW_SHEET_WIDTH, остальные — MftlrsPage.dialogWidth
    hasBack: Boolean = false,
    hasCancel: Boolean = false, // MftlrsPage.hasCancel
    content: @Composable () -> Unit,
) {
    val header = PageHeaderState(
        title = title,
        hasBack = hasBack,
        hasClose = frame.isWindow && title != null && !hasBack && !hasCancel,
    )

    MftlrsTheme {
        Surface(
            modifier = Modifier.width(width),
            shape = when (frame) {
                PageFrame.SHEET ->
                    MaterialTheme.shapes.extraLarge.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize)
                PageFrame.SCREEN -> RectangleShape
                PageFrame.DIALOG -> MaterialTheme.shapes.extraLarge
                PageFrame.POPOVER -> MaterialTheme.shapes.large
            },
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(modifier = Modifier.padding(bottom = contentBottomPadding(frame))) {
                if (frame == PageFrame.SHEET) {
                    BottomSheetDefaults.DragHandle(modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(topArea(header, frame)),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    if (header.isShown) {
                        PageHeader(from = null, to = header, fraction = { 1f }, onBack = {}, onClose = {})
                    }
                }
                content()
            }
        }
    }
}
