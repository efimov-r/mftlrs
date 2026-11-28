/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.tooling.preview.PreviewLightDark
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageInputContent
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.ParcelableParceler

// «Перейти к…» в меню панели и Ctrl+L: путь текущей папки, выделен целиком — ввод заменяет его. Путь не изменился —
// окно закрывается
@Parcelize
internal data class NavigateToPage(val path: @WriteWith<ParcelableParceler> Path) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_navigate_to_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val initialText = path.toUserFriendlyString()
        val text = rememberMftlrsPageTextFieldState("path", initialText, TextRange(0, initialText.length))
        MftlrsPageInput(
            state = text,
            confirmText = stringResource(android.R.string.ok),
            onConfirm = { screen.onNavigateToPathOk(path, text.text.toString()) },
        )
    }
}

@PreviewLightDark
@Composable
private fun NavigateToPagePreview() {
    PagePreview(title = stringResource(R.string.file_list_navigate_to_title), isDialog = false, hasCancel = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("/storage/emulated/0/Download"),
            errorRes = null,
            focusRequester = remember { FocusRequester() },
            confirmText = stringResource(android.R.string.ok),
            onConfirm = {},
            onCancel = {},
        )
    }
}
