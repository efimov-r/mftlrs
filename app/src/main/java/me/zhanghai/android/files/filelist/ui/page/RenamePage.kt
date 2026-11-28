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
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.baseName
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageInputContent
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState

// «Переименовать» в меню файла: поле с прежним именем, выделено имя без расширения. Имя не изменилось — окно
// закрывается без переименования
@Parcelize
internal data class RenamePage(val file: FileItem) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.rename)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val name = rememberMftlrsPageTextFieldState("name", file.name, TextRange(0, file.baseName.length))
        MftlrsPageInput(
            state = name,
            confirmText = stringResource(R.string.rename),
            onConfirm = { screen.onRenameFileOk(file, name.text.toString()) },
        )
    }
}

@PreviewLightDark
@Composable
private fun RenamePagePreview() {
    PagePreview(title = stringResource(R.string.rename), isDialog = true, hasCancel = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("notes.txt", TextRange(0, 5)),
            errorRes = null,
            focusRequester = remember { FocusRequester() },
            confirmText = stringResource(R.string.rename),
            onConfirm = {},
            onCancel = {},
        )
    }
}
