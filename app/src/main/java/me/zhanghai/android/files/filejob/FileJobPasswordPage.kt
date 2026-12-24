/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Parcelable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.ui.compose.MftlrsButtonWork
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsPasswordField
import me.zhanghai.android.files.ui.compose.rememberMftlrsButtonWork
import me.zhanghai.android.files.ui.compose.rememberMftlrsHeld
import me.zhanghai.android.files.ui.page.MFTLRS_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsPageFocus
import me.zhanghai.android.files.ui.page.rememberMftlrsPageFocus
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.isRunning

private const val PASSWORD_FOCUS_KEY = "password"

// Ответ на вопрос операции — тому, кто показал окно: колбэк в поля страницы не положить, она Parcelable
internal val LocalFileJobPasswordAnswer = staticCompositionLocalOf<(FileJobPasswordAction) -> Unit> {
    error("Нет LocalFileJobPasswordAnswer: страница открыта не в окне пароля архива")
}

@Parcelize
internal data class FileJobPasswordQuestion(
    val file: @WriteWith<ParcelableParceler> Path, // файл в архиве, на котором остановилась операция
    val needsOtherPassword: Boolean, // у архива уже есть подошедшие пароли, но к этому файлу — ни один
) : Parcelable

// Архив под паролем: карточка архива, поле и «Продолжить», «Пропустить» (сразу все файлы архива, к которым нет пароля;
// вариант «а» владельца), «Остановить операцию». Пароль проверяется здесь же (FileJobPasswordViewModel): неверный —
// красным под полем, введённое остаётся; поправили — ошибка уходит. Окно — как у FileJobErrorPage: по центру, тап мимо
// не закрывает
@Parcelize
internal data class FileJobPasswordPage(val question: FileJobPasswordQuestion) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    override val isDismissibleOutside: Boolean
        get() = false

    @Composable
    override fun title(): String = stringResource(R.string.file_action_archive_password_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val onAnswer = LocalFileJobPasswordAnswer.current
        val viewModel = viewModel { FileJobPasswordViewModel() }
        val checkState by viewModel.checkState.collectAsState()
        val password = rememberMftlrsPageTextFieldState("password")
        var isPasswordVisible by rememberMftlrsPageState("isPasswordVisible") { false }
        val focus = rememberMftlrsPageFocus(PASSWORD_FOCUS_KEY)

        val success = checkState as? ActionState.Success
        val canContinue = success?.result == true || checkState is ActionState.Error
        val work = rememberMftlrsButtonWork(checkState.isRunning || canContinue) // подошёл — работает, пока окно уходит
        val wrongPassword = rememberMftlrsHeld(success?.takeIf { !it.result }?.argument, work)
        val text = password.text.toString()

        val answer = { action: FileJobPasswordAction ->
            onAnswer(action)
            close()
        }
        LaunchedEffect(canContinue) {
            if (canContinue) answer(FileJobPasswordAction.CONTINUE)
        }

        val archiveFile = question.file.archiveFile
        FileJobPasswordPageContent(
            archiveName = archiveFile.fileName.toString(),
            archiveDirectory = archiveFile.parent?.toUserFriendlyString(),
            mimeType = MimeType.guessFromPath(archiveFile.toString()),
            otherPasswordFileName = if (question.needsOtherPassword) question.file.fileName.toString() else null,
            password = password,
            isPasswordVisible = isPasswordVisible,
            isWrong = text.isNotEmpty() && text == wrongPassword,
            work = work,
            buttonsInRow = isWide,
            fieldModifier = Modifier.mftlrsPageFocus(focus, PASSWORD_FOCUS_KEY),
            onPasswordVisibleChange = { isPasswordVisible = it },
            onContinue = { if (!work.isBusy) viewModel.check(question.file, text) },
            onAnswer = answer,
        )
    }
}

@Composable
private fun FileJobPasswordPageContent(
    archiveName: String,
    archiveDirectory: String?,
    mimeType: MimeType,
    otherPasswordFileName: String?, // файл, которому нужен другой пароль; null — пароль спрашивают впервые
    password: TextFieldState,
    isPasswordVisible: Boolean,
    isWrong: Boolean,
    work: MftlrsButtonWork,
    buttonsInRow: Boolean,
    fieldModifier: Modifier = Modifier,
    onPasswordVisibleChange: (Boolean) -> Unit,
    onContinue: () -> Unit,
    onAnswer: (FileJobPasswordAction) -> Unit,
) {
    val confirm = onContinue.takeIf { password.text.isNotEmpty() }
    val buttons = listOf(
        MftlrsChoiceButton(
            stringResource(R.string.file_action_archive_password_continue), MftlrsChoiceRole.PRIMARY, confirm
        ),
        MftlrsChoiceButton(
            stringResource(R.string.skip), MftlrsChoiceRole.SECONDARY, { onAnswer(FileJobPasswordAction.SKIP) }
        ),
        MftlrsChoiceButton(
            stringResource(R.string.file_job_error_stop), MftlrsChoiceRole.CANCEL,
            { onAnswer(FileJobPasswordAction.STOP) }
        ),
    )

    MftlrsChoice(buttons = buttons, buttonsInRow = buttonsInRow, isCancelApart = true, work = work) {
        FileJobFileCard(name = archiveName, mimeType = mimeType, detail = archiveDirectory)
        MftlrsPasswordField(
            state = password,
            label = stringResource(R.string.storage_edit_server_password),
            isVisible = isPasswordVisible,
            onVisibleChange = onPasswordVisibleChange,
            modifier = fieldModifier,
            supportingText = when {
                isWrong -> stringResource(R.string.file_action_archive_password_error_incorrect)
                otherPasswordFileName != null ->
                    stringResource(R.string.file_action_archive_password_other_format, otherPasswordFileName)
                else -> "" // место под ошибку
            },
            isError = isWrong,
            imeAction = ImeAction.Done,
            onImeAction = { confirm?.invoke() },
        )
    }
}

@PreviewLightDark
@Composable
private fun FileJobPasswordPageNarrowPreview() {
    FileJobPasswordPreview(isWide = false)
}

@PreviewLightDark
@Composable
private fun FileJobPasswordPageWidePreview() {
    FileJobPasswordPreview(isWide = true)
}

@PreviewLightDark
@Composable
private fun FileJobPasswordPageWrongPreview() {
    FileJobPasswordPreview(isWide = false, password = "1235", isWrong = true)
}

// Другие файлы архива открылись прежним паролем, этот — нет
@PreviewLightDark
@Composable
private fun FileJobPasswordPageOtherPreview() {
    FileJobPasswordPreview(isWide = false, otherPasswordFileName = "report.pdf")
}

@Composable
private fun FileJobPasswordPreview(
    isWide: Boolean,
    password: String = "",
    isWrong: Boolean = false,
    otherPasswordFileName: String? = null,
) {
    PagePreview(
        title = stringResource(R.string.file_action_archive_password_title),
        isDialog = true,
        width = if (isWide) MFTLRS_DIALOG_WIDTH else 328.dp, // телефон 360 dp без полей
        hasCancel = true,
    ) {
        FileJobPasswordPageContent(
            archiveName = "secret.zip",
            archiveDirectory = "/storage/emulated/0/Download",
            mimeType = "application/zip".asMimeType(),
            otherPasswordFileName = otherPasswordFileName,
            password = rememberTextFieldState(password),
            isPasswordVisible = false,
            isWrong = isWrong,
            work = MftlrsButtonWork.IDLE,
            buttonsInRow = isWide,
            onPasswordVisibleChange = {},
            onContinue = {},
            onAnswer = {},
        )
    }
}
