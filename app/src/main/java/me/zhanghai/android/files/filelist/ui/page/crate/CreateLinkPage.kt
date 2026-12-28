/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.crate

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.AccessDeniedException
import java8.nio.file.Path
import kotlinx.coroutines.flow.drop
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.parseSymbolicLinkTargetInput
import me.zhanghai.android.files.file.relativizeSymbolicLinkTarget
import me.zhanghai.android.files.filelist.CreateSymbolicLinksError
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.filelist.SymbolicLinkCreationViewModel
import me.zhanghai.android.files.filelist.followSymbolicLinkName
import me.zhanghai.android.files.filelist.symbolicLinkTargetName
import me.zhanghai.android.files.filelist.ui.CreateLinksErrorText
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.filelist.ui.SymbolicLinkKindRow
import me.zhanghai.android.files.filelist.ui.SymbolicLinkTargetLine
import me.zhanghai.android.files.ui.compose.MftlrsButtonWork
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.compose.rememberMftlrsButtonWork
import me.zhanghai.android.files.ui.compose.rememberMftlrsHeld
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.ParcelableParceler

// «+» → «Ссылка» в directory: поле «Цель» с кнопкой выбора (файл или папка в этом хранилище) и «Имя ссылки» — без
// фокуса и клавиатуры: обычно цель выбирают кнопкой. Цель руками — абсолютный путь или от directory, может не
// существовать (будет битая ссылка). «Абсолютная | Относительная» и строка того, что запишется, — как в «Создать ссылки
// здесь»; ошибка — крупно внизу, окно остаётся. «Создать» неактивна без цели и с плохим именем; пока идёт создание —
// работает (MftlrsButtonWork: нажатой, дольше 200 мс — крутилка). Создана — окно закрывается
@Parcelize
internal data class CreateLinkPage(val directory: @WriteWith<ParcelableParceler> Path) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_create_link_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val viewModel = viewModel { SymbolicLinkCreationViewModel() }
        val creation by viewModel.creation.collectAsState()
        val targetField = rememberMftlrsPageTextFieldState("target")
        val nameField = rememberMftlrsPageTextFieldState("name")
        var isRelative by rememberMftlrsPageState("isRelative") { false }
        val focusManager = LocalFocusManager.current
        val pickTarget = rememberLauncherForActivityResult(FileListActivity.PickLinkTargetContract()) { target ->
            target?.let { targetField.setTextAndPlaceCursorAtEnd(it.toString()) } // путь в своём хранилище
        }

        LinkInputEffects(directory, targetField, nameField, { isRelative }, onEdit = { viewModel.clearError() })
        LaunchedEffect(creation.isCreated) {
            if (creation.isCreated) close()
        }

        val work = rememberMftlrsButtonWork(creation.isCreating || creation.isCreated) // создана — работает, пока окно уходит
        val error = rememberMftlrsHeld(creation.error, work)
        val targetText = targetField.text.toString()
        val target = directory.parseSymbolicLinkTargetInput(targetText)
        val nameText = nameField.text.toString().trim()
        val nameInput = screen.checkSymbolicLinkName(nameText)
        val create: (() -> Unit)? = if (target != null && nameInput is NameInput.Valid) {
            { if (isOnTop) viewModel.create(listOf(target), directory, nameInput.name, isRelative) } // Enter в уходящем
        } else {
            null
        }
        val isTargetInvalid = targetText.isNotBlank() && target == null
        // Пустое — без текста, кнопка неактивна; недопустимое или занятое — текст под полем. Пока окно ждёт и уходит —
        // прежнее: созданная ссылка уже в списке, и имя «занято»
        val nameErrorRes = rememberMftlrsHeld(
            (nameInput as? NameInput.Invalid)?.errorRes?.takeIf { nameText.isNotEmpty() },
            work,
        )
        // Пустая строка держит высоту: окно не прыгает, когда цель появится
        val targetString = when {
            target == null -> ""
            isRelative -> directory.relativizeSymbolicLinkTarget(target)
            else -> target.toString()
        }

        CreateLinkPageContent(
            targetField = targetField,
            nameField = nameField,
            isTargetInvalid = isTargetInvalid,
            nameErrorRes = nameErrorRes,
            isRelative = isRelative,
            onIsRelativeChange = { isRelative = it },
            targetString = targetString,
            error = error,
            onPickTarget = {
                focusManager.clearFocus()
                pickTarget.launch(directory)
            },
            onCreate = create,
            onCancel = { close() },
            work = work,
        )
    }
}

@Composable
private fun CreateLinkPageContent(
    targetField: TextFieldState,
    nameField: TextFieldState,
    isTargetInvalid: Boolean,
    @StringRes nameErrorRes: Int?,
    isRelative: Boolean,
    onIsRelativeChange: (Boolean) -> Unit,
    targetString: String, // что запишется в ссылку; пустая — цели нет
    error: CreateSymbolicLinksError?,
    onPickTarget: () -> Unit,
    onCreate: (() -> Unit)?, // null — «Создать» неактивна
    onCancel: () -> Unit,
    work: MftlrsButtonWork = MftlrsButtonWork.IDLE,
) {
    val createText = stringResource(R.string.file_list_action_create)
    val retryText = stringResource(R.string.retry)
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(
                if (error != null) retryText else createText,
                MftlrsChoiceRole.PRIMARY,
                onCreate,
                otherTexts = listOf(createText, retryText),
            ),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = true,
        work = work,
    ) {
        MftlrsTextField(
            state = targetField,
            label = stringResource(R.string.file_create_link_target),
            trailingIcon = {
                MftlrsIconButton(
                    onClick = onPickTarget,
                    label = stringResource(R.string.file_create_link_pick_target),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.directory_icon_white_24dp),
                        contentDescription = null,
                    )
                }
            },
            supportingText = if (isTargetInvalid) stringResource(R.string.file_list_path_error_invalid) else null,
            isError = isTargetInvalid,
            imeAction = ImeAction.Next,
        )
        MftlrsTextField(
            state = nameField,
            label = stringResource(R.string.file_list_create_link_name),
            supportingText = nameErrorRes?.let { stringResource(it) },
            isError = nameErrorRes != null,
            imeAction = ImeAction.Done,
            onImeAction = { if (!work.isBusy) onCreate?.invoke() },
        )
        SymbolicLinkKindRow(isRelative = isRelative, onIsRelativeChange = onIsRelativeChange)
        SymbolicLinkTargetLine(targetString)
        error?.let { CreateLinksErrorText(it) }
    }
}

@Composable
private fun CreateLinkPagePreview(
    isDialog: Boolean,
    target: String,
    name: String,
    @StringRes nameErrorRes: Int? = null,
    isRelative: Boolean = false,
    targetString: String = target,
    error: CreateSymbolicLinksError? = null,
) {
    PagePreview(title = stringResource(R.string.file_create_link_title), isDialog = isDialog, hasBack = true) {
        CreateLinkPageContent(
            targetField = rememberTextFieldState(target),
            nameField = rememberTextFieldState(name),
            isTargetInvalid = false,
            nameErrorRes = nameErrorRes,
            isRelative = isRelative,
            onIsRelativeChange = {},
            targetString = targetString,
            error = error,
            onPickTarget = {},
            onCreate = if (target.isNotEmpty() && name.isNotEmpty() && nameErrorRes == null) ({}) else null,
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateLinkPageEmptyPreview() {
    CreateLinkPagePreview(isDialog = false, target = "", name = "")
}

@PreviewLightDark
@Composable
private fun CreateLinkPageFilledPreview() {
    CreateLinkPagePreview(
        isDialog = true,
        target = "/data/local/tmp/notes/target.txt",
        name = "target.txt",
        isRelative = true,
        targetString = "notes/target.txt",
    )
}

@PreviewLightDark
@Composable
private fun CreateLinkPageNameErrorPreview() {
    CreateLinkPagePreview(
        isDialog = false,
        target = "/data/local/tmp/notes/target.txt",
        name = "target.txt",
        nameErrorRes = R.string.file_name_error_already_exists,
    )
}

@PreviewLightDark
@Composable
private fun CreateLinkPageCreationErrorPreview() {
    CreateLinkPagePreview(
        isDialog = true,
        target = "/data/local/tmp/notes/target.txt",
        name = "target.txt",
        error = CreateSymbolicLinksError(
            failedNames = listOf("target.txt"),
            totalCount = 1,
            exception = AccessDeniedException("/data/local/tmp/target.txt"),
        ),
    )
}

// Имя ссылки следует за целью, пока его не правили руками; любая правка убирает прежнюю ошибку
@Composable
private fun LinkInputEffects(
    directory: Path,
    target: TextFieldState,
    name: TextFieldState,
    isRelative: () -> Boolean,
    onEdit: () -> Unit,
) {
    LaunchedEffect(target, name, directory) {
        var oldTargetName = symbolicLinkTargetName(directory, target.text.toString())
        snapshotFlow { target.text.toString() }.collect { text ->
            val targetName = symbolicLinkTargetName(directory, text)
            val nameText = name.text.toString()
            val newName = followSymbolicLinkName(nameText, oldTargetName, targetName)
            if (newName != nameText) name.setTextAndPlaceCursorAtEnd(newName)
            oldTargetName = targetName
        }
    }
    LaunchedEffect(target, name) {
        snapshotFlow { Triple(target.text.toString(), name.text.toString(), isRelative()) }
            .drop(1)
            .collect { onEdit() }
    }
}
