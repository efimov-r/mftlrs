/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.ui.compose.MftlrsButtonWork
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsTextField

private const val INPUT_FOCUS_KEY = "MftlrsPageInput"

// Страница с полем ввода: поле в фокусе с клавиатурой, под ним content (переключатели, второе поле), кнопки в ряд —
// главная и «Отмена»; Enter — главная. onConfirm проверяет ввод и возвращает строку ошибки (@StringRes) или null — тогда
// окно закрывается. Под полем всегда строка под ошибку — высота не прыгает; ошибка пропадает при изменении текста и
// переживает смену ширины окна. Поле — rememberMftlrsPageTextFieldState страницы; у страницы — hasCancel = true.
// Второе поле в content помечается Modifier.mftlrsPageFocus(focus, key) — focus из rememberMftlrsPageInputFocus(), тот
// же передать сюда: после смены ширины фокус вернётся в него, а не в первое. finish — чем уйти после главной кнопки без
// ошибки: по умолчанию закрыть окно; страница поверх другой («Свойства») — back(); действие асинхронное — {}, страница
// уходит сама, когда оно закончится, а пока ждёт — work (главная кнопка с крутилкой, Enter не действует).
// otherConfirmTexts — прочие тексты главной кнопки («Повторить»): размер — по самому большому. onCancel — «Отмена», по
// умолчанию как finish. label — подпись поля, keyboardType — клавиатура (число)
@Composable
fun MftlrsPageScope.MftlrsPageInput(
    state: TextFieldState,
    confirmText: String,
    onConfirm: () -> Int?,
    focus: MftlrsPageFocus = rememberMftlrsPageInputFocus(),
    finish: () -> Unit = { close() },
    onCancel: () -> Unit = finish,
    otherConfirmTexts: List<String> = emptyList(),
    work: MftlrsButtonWork? = null,
    label: String? = null,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    var errorRes by rememberMftlrsPageState<Int?>("MftlrsPageInput.error") { null }
    val confirm: () -> Unit = confirm@{
        if (work?.isBusy == true || !isOnTop) return@confirm // второй Enter, пока окно уходит
        val error = onConfirm()
        if (error == null) {
            finish()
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
        onCancel = onCancel,
        fieldModifier = Modifier.mftlrsPageFocus(focus, INPUT_FOCUS_KEY),
        otherConfirmTexts = otherConfirmTexts,
        work = work,
        label = label,
        keyboardType = keyboardType,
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
    otherConfirmTexts: List<String> = emptyList(),
    work: MftlrsButtonWork? = null,
    label: String? = null,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(confirmText, MftlrsChoiceRole.PRIMARY, onConfirm, otherConfirmTexts),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = true,
        work = work ?: MftlrsButtonWork.IDLE,
    ) {
        MftlrsTextField(
            state = state,
            modifier = fieldModifier,
            label = label,
            supportingText = errorRes?.let { stringResource(it) }.orEmpty(), // пустая строка держит место
            isError = errorRes != null,
            keyboardType = keyboardType,
            imeAction = ImeAction.Done,
            onImeAction = onConfirm,
        )
        content()
    }
}
