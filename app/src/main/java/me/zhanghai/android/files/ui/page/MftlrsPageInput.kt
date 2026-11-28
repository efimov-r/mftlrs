/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole

private const val INPUT_FOCUS_KEY = "MftlrsPageInput"

// Страница с полем ввода: поле в фокусе с клавиатурой, под ним content (переключатели, второе поле), кнопки в ряд —
// главная и «Отмена»; Enter — главная. onConfirm проверяет ввод и возвращает строку ошибки (@StringRes) или null — тогда
// окно закрывается. Под полем всегда строка под ошибку — высота не прыгает; ошибка пропадает при изменении текста и
// переживает смену ширины окна. Поле — rememberMftlrsPageTextFieldState страницы; у страницы — hasCancel = true.
// Второе поле в content помечается Modifier.mftlrsPageFocus(focus, key) — focus из rememberMftlrsPageInputFocus(), тот
// же передать сюда: после смены ширины фокус вернётся в него, а не в первое
@Composable
fun MftlrsPageScope.MftlrsPageInput(
    state: TextFieldState,
    confirmText: String,
    onConfirm: () -> Int?,
    focus: MftlrsPageFocus = rememberMftlrsPageInputFocus(),
    content: @Composable ColumnScope.() -> Unit = {},
) {
    var errorRes by rememberMftlrsPageState<Int?>("MftlrsPageInput.error") { null }
    val confirm: () -> Unit = {
        val error = onConfirm()
        if (error == null) {
            close()
        } else {
            errorRes = error
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }
            .drop(1)
            .collect { errorRes = null }
    }

    MftlrsPageInputContent(
        state = state,
        errorRes = errorRes,
        confirmText = confirmText,
        onConfirm = confirm,
        onCancel = { close() },
        fieldModifier = Modifier.mftlrsPageFocus(focus, INPUT_FOCUS_KEY),
        content = content,
    )
}

// Фокус страницы с MftlrsPageInput: сначала — её поле
@Composable
fun rememberMftlrsPageInputFocus(): MftlrsPageFocus = rememberMftlrsPageFocus(INPUT_FOCUS_KEY)

// Без состояния — для превью страниц (PagePreview)
@Composable
internal fun MftlrsPageInputContent(
    state: TextFieldState,
    @StringRes errorRes: Int?,
    confirmText: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    fieldModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(confirmText, MftlrsChoiceRole.PRIMARY, onConfirm),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = true,
    ) {
        OutlinedTextField(
            state = state,
            modifier = fieldModifier.fillMaxWidth(),
            isError = errorRes != null,
            supportingText = { Text(errorRes?.let { stringResource(it) }.orEmpty()) }, // пустая строка держит место
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { onConfirm() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
        content()
    }
}
