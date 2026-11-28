/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.crate

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.PreviewLightDark
import kotlinx.coroutines.flow.drop
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState

// «+»: имя нового файла или папки в текущей папке — поле в фокусе с клавиатурой, «Отмена» и «Создать», Enter —
// «Создать». Под полем всегда строка под ошибку — высота не прыгает; ошибка пропадает при изменении текста. Поле у
// каждой страницы своё: вернулся к выбору и выбрал снова — поле пустое; смену ширины окна переживает. Первая в стеке —
// «Новая папка» при выборе папки и сохранении для другого приложения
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
        var errorRes by rememberMftlrsPageState<Int?>("error") { null } // @StringRes
        val focusRequester = remember { FocusRequester() }
        val confirm: () -> Unit = {
            val error = screen.onCreateOk(name.text.toString(), isDirectory)
            if (error == null) {
                close()
            } else {
                errorRes = error
            }
        }

        LaunchedEffect(name) {
            snapshotFlow { name.text.toString() }
                .drop(1)
                .collect { errorRes = null }
        }
        LaunchedEffect(Unit) {
            withFrameNanos {} // страница размещается в этом кадре; контейнер успевает снять прежний фокус
            focusRequester.requestFocus() // клавиатура выезжает вместе со сдвигом
        }

        CreateNamePageContent(
            name = name,
            errorRes = errorRes,
            focusRequester = focusRequester,
            onConfirm = confirm,
            onCancel = { close() },
        )
    }
}

@Composable
private fun CreateNamePageContent(
    name: TextFieldState,
    @StringRes errorRes: Int?,
    focusRequester: FocusRequester,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.file_list_action_create), MftlrsChoiceRole.PRIMARY, onConfirm),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = true,
    ) {
        OutlinedTextField(
            state = name,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            isError = errorRes != null,
            supportingText = { Text(errorRes?.let { stringResource(it) }.orEmpty()) }, // пустая строка держит место
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { onConfirm() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateNamePageSheetPreview() {
    PagePreview(title = stringResource(R.string.file_create_directory_title), isDialog = false, hasBack = true) {
        CreateNamePageContent(
            name = rememberTextFieldState("Documents"),
            errorRes = null,
            focusRequester = remember { FocusRequester() },
            onConfirm = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateNamePageErrorPreview() {
    PagePreview(title = stringResource(R.string.file_create_file_title), isDialog = true, hasBack = true) {
        CreateNamePageContent(
            name = rememberTextFieldState("notes.txt"),
            errorRes = R.string.file_name_error_already_exists,
            focusRequester = remember { FocusRequester() },
            onConfirm = {},
            onCancel = {},
        )
    }
}
