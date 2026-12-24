/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Parcelable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.provider.common.PosixFileStore
import me.zhanghai.android.files.ui.compose.MftlrsButtonLabel
import me.zhanghai.android.files.ui.compose.MftlrsCheckboxRow
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsErrorText
import me.zhanghai.android.files.ui.compose.MftlrsFilledTonalButton
import me.zhanghai.android.files.ui.compose.rememberMftlrsButtonWork
import me.zhanghai.android.files.ui.page.MFTLRS_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.isRunning

// Ответ на вопрос операции — тому, кто показал окно: колбэк в поля страницы не положить, она Parcelable
internal val LocalFileJobErrorAnswer = staticCompositionLocalOf<(FileJobErrorAction, Boolean) -> Unit> {
    error("Нет LocalFileJobErrorAnswer: страница открыта не в окне ошибки операции")
}

// Что показать в окне ошибки; собирает операция (FileJobs.kt)
@Parcelize
internal data class FileJobErrorQuestion(
    val title: String,
    val name: String,
    val mimeType: MimeType, // значок файла
    val detail: String? = null, // под именем: куда («в /…/Download»), новое имя или значение («→ rw-r--r--»)
    val reason: String, // TODO(mftlrs): пока сырой e.toString() — заменить на FileError (todo, «Следующая сессия»)
    val hint: String? = null, // что сделать
    val readOnlyFileStore: @WriteWith<ParcelableParceler> PosixFileStore? = null, // можно перемонтировать для записи
    val canRetry: Boolean = true,
    val canSkip: Boolean = true, // false — операция из одного действия: только повторить или отменить
    val canSkipAll: Boolean = false, // файл не последний: есть что пропускать дальше
) : Parcelable {
    // «Назад» и закрытое окно: пропустить один файл, а где пропуска нет — отменить операцию
    val dismissAction: FileJobErrorAction
        get() = if (canSkip) FileJobErrorAction.SKIP else FileJobErrorAction.STOP
}

// Ошибка посреди операции: какой файл и куда, причина, «Повторить», «Пропустить» (с флажком — и остальные ошибки до
// конца операции), «Остановить операцию». По центру в любом окне (isAlwaysDialog): вопрос выходит сам, панель снизу
// выезжала бы под палец. Кнопки в узком окне столбцом, в широком в ряд. Тап мимо не закрывает: операция ждёт ответа
@Parcelize
internal data class FileJobErrorPage(val question: FileJobErrorQuestion) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    override val isDismissibleOutside: Boolean
        get() = false

    @Composable
    override fun title(): String = question.title

    @Composable
    override fun MftlrsPageScope.Content() {
        val onAnswer = LocalFileJobErrorAnswer.current
        val viewModel = viewModel { FileJobErrorViewModel() }
        val remountState by viewModel.remountState.collectAsState()
        var isSkipAll by rememberMftlrsPageState("isSkipAll") { false }

        FileJobErrorPageContent(
            question = question,
            storeName = question.readOnlyFileStore?.name(),
            remountState = remountState,
            isSkipAll = isSkipAll,
            buttonsInRow = isWide,
            onSkipAllChange = { isSkipAll = it },
            onRemount = { question.readOnlyFileStore?.let { viewModel.remount(it) } },
            onAnswer = { action ->
                onAnswer(action, action == FileJobErrorAction.SKIP && question.canSkipAll && isSkipAll)
                close()
            },
        )
    }
}

@Composable
private fun FileJobErrorPageContent(
    question: FileJobErrorQuestion,
    storeName: String?, // хранилище только для чтения; null — перемонтировать нечего
    remountState: ActionState<PosixFileStore, Unit>,
    isSkipAll: Boolean,
    buttonsInRow: Boolean,
    onSkipAllChange: (Boolean) -> Unit,
    onRemount: () -> Unit,
    onAnswer: (FileJobErrorAction) -> Unit,
) {
    val retry = stringResource(R.string.retry)
    val skip = stringResource(R.string.skip)
    val stop = stringResource(if (question.canSkip) R.string.file_job_error_stop else android.R.string.cancel)
    val buttons = buildList {
        if (question.canRetry) {
            add(MftlrsChoiceButton(retry, MftlrsChoiceRole.PRIMARY, { onAnswer(FileJobErrorAction.RETRY) }))
        }
        if (question.canSkip) {
            val role = if (question.canRetry) MftlrsChoiceRole.SECONDARY else MftlrsChoiceRole.PRIMARY
            add(MftlrsChoiceButton(skip, role, { onAnswer(FileJobErrorAction.SKIP) }))
        }
        add(MftlrsChoiceButton(stop, MftlrsChoiceRole.CANCEL, { onAnswer(FileJobErrorAction.STOP) }))
    }

    // «Отмена» операции из одного действия — на обычном месте, рядом с «Повторить»
    MftlrsChoice(buttons = buttons, buttonsInRow = buttonsInRow, isCancelApart = question.canSkip) {
        FileJobFileCard(name = question.name,mimeType = question.mimeType, detail = question.detail)
        MftlrsErrorText(
            message = question.reason,
            reason = null,
            modifier = Modifier.padding(top = 8.dp),
            details = listOfNotNull(question.hint),
        )
        if (storeName != null) {
            Remount(storeName = storeName, state = remountState, onRemount = onRemount)
        }
        if (question.canSkipAll) {
            MftlrsCheckboxRow(
                text = stringResource(R.string.file_job_error_skip_all),
                isChecked = isSkipAll,
                horizontalPadding = 0.dp,
                onCheckedChange = onSkipAllChange,
            )
        }
    }
}

// Хранилище смонтировано только для чтения (root): кнопка, после удачи — строка вместо неё, дальше «Повторить»
@Composable
private fun Remount(storeName: String, state: ActionState<PosixFileStore, Unit>, onRemount: () -> Unit) {
    val work = rememberMftlrsButtonWork(state.isRunning)

    if (state is ActionState.Success && !work.isBusy) {
        Text(
            text = stringResource(R.string.file_job_remount_success_format, storeName),
            modifier = Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    if (state is ActionState.Error && !work.isBusy) {
        MftlrsErrorText(message = state.throwable.toString(), reason = null)
    }
    MftlrsFilledTonalButton(onClick = onRemount, modifier = Modifier.fillMaxWidth()) {
        MftlrsButtonLabel(text = stringResource(R.string.file_job_error_remount), work = work)
    }
}

private val PREVIEW_QUESTION = FileJobErrorQuestion(
    title = "Couldn't extract",
    name = "notes.txt",
    mimeType = "text/plain".asMimeType(),
    detail = "to /storage/emulated/0/Download/broken",
    reason = "java8.nio.file.FileSystemException: /notes.txt: ZIP decompression failed (-3)",
    canSkipAll = true,
)

@PreviewLightDark
@Composable
private fun FileJobErrorPageNarrowPreview() {
    FileJobErrorPreview(PREVIEW_QUESTION, isWide = false)
}

@PreviewLightDark
@Composable
private fun FileJobErrorPageWidePreview() {
    FileJobErrorPreview(PREVIEW_QUESTION, isWide = true)
}

// Ссылка: подсказка под причиной; файл последний — без флажка
@PreviewLightDark
@Composable
private fun FileJobErrorPageLinkPreview() {
    FileJobErrorPreview(
        question = PREVIEW_QUESTION.copy(
            name = "current",
            hint = stringResource(R.string.file_job_symbolic_link_error_message_format, "broken"),
            canSkipAll = false,
        ),
        isWide = false,
    )
}

// Только для чтения: перемонтировать; операция из одного действия — без «Пропустить»
@PreviewLightDark
@Composable
private fun FileJobErrorPageReadOnlyPreview() {
    FileJobErrorPreview(
        question = PREVIEW_QUESTION.copy(
            title = "Couldn't rename",
            name = "hosts",
            detail = "→ hosts.old",
            reason = "ReadOnlyFileSystemException: /system/etc/hosts",
            canSkip = false,
            canSkipAll = false,
        ),
        isWide = false,
        storeName = "/system",
    )
}

@Composable
private fun FileJobErrorPreview(question: FileJobErrorQuestion, isWide: Boolean, storeName: String? = null) {
    PagePreview(
        title = question.title,
        isDialog = true,
        width = if (isWide) MFTLRS_DIALOG_WIDTH else 328.dp, // телефон 360 dp без полей
        hasCancel = true,
    ) {
        FileJobErrorPageContent(
            question = question,
            storeName = storeName,
            remountState = ActionState.Ready(),
            isSkipAll = false,
            buttonsInRow = isWide,
            onSkipAllChange = {},
            onRemount = {},
            onAnswer = {},
        )
    }
}
