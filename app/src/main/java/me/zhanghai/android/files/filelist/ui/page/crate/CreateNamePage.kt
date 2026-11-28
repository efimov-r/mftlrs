/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.crate

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageInputContent
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState

// «+»: имя нового файла или папки в текущей папке — MftlrsPageInput, «Отмена» и «Создать». Поле у каждой страницы своё:
// вернулся к выбору и выбрал снова — поле пустое; смену ширины окна переживает. Первая в стеке — «Новая папка» при
// выборе папки и сохранении для другого приложения
@Parcelize
internal data class CreateNamePage(val isDirectory: Boolean) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String =
        stringResource(if (isDirectory) R.string.file_create_directory_title else R.string.file_create_file_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val name = rememberMftlrsPageTextFieldState("name")
        MftlrsPageInput(
            state = name,
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = { screen.onCreateOk(name.text.toString(), isDirectory) },
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateNamePageSheetPreview() {
    PagePreview(title = stringResource(R.string.file_create_directory_title), isDialog = false, hasBack = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("Documents"),
            errorRes = null,
            focusRequester = remember { FocusRequester() },
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateNamePageErrorPreview() {
    PagePreview(title = stringResource(R.string.file_create_file_title), isDialog = true, hasBack = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("notes.txt"),
            errorRes = R.string.file_name_error_already_exists,
            focusRequester = remember { FocusRequester() },
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = {},
            onCancel = {},
        )
    }
}
