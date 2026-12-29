/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsPickField
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.launchSafe

// Правка закладки: имя и папка (тап — выбор папки), «Сохранить», «Удалить» (вопрос — RemoveBookmarkPage) и «Отмена»;
// Enter — «Сохранить». Клавиатура сама не открывается: сюда приходят и сменить папку, и удалить. Имя пустое,
// недопустимое или занятое — ошибка под полем, как при добавлении (AddBookmarkPage); выбрана папка другой закладки — тост
@Parcelize
internal data class EditBookmarkPage(private val bookmarkDirectory: BookmarkDirectory) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    override val isSheetDraggedByContent: Boolean
        get() = false // взмах по полям не закрывает: введённое пропало бы

    @Composable
    override fun title(): String = stringResource(R.string.navigation_edit_bookmark_directory_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val focusManager = LocalFocusManager.current
        val nameField = rememberMftlrsPageTextFieldState("name", bookmarkDirectory.getName(context))
        var nameErrorRes by rememberMftlrsPageState<Int?>("nameError") { null }
        var path by rememberMftlrsPageState("path") { bookmarkDirectory.path }
        val pickDirectory = rememberLauncherForActivityResult(FileListActivity.OpenDirectoryContract()) { result ->
            result ?: return@rememberLauncherForActivityResult
            val existing = BookmarkDirectories.findOtherByPath(bookmarkDirectory.id, result)
            if (existing != null) { // остаётся прежняя папка
                context.showBookmarkExistsToast(existing)
                return@rememberLauncherForActivityResult
            }
            // В поле имя прежней папки — теперь новой; своё имя остаётся
            if (nameField.text.toString() == BookmarkDirectories.getDefaultName(path, context)) {
                nameField.setTextAndPlaceCursorAtEnd(BookmarkDirectories.getDefaultName(result, context))
            }
            path = result
        }

        LaunchedEffect(nameField) {
            snapshotFlow { nameField.text.toString() }
                .drop(1)
                .collect { nameErrorRes = null }
        }

        EditBookmarkPageContent(
            nameField = nameField,
            nameErrorRes = nameErrorRes,
            path = path.toUserFriendlyString(),
            buttonsInRow = isWide,
            onPickDirectory = {
                focusManager.clearFocus()
                pickDirectory.launchSafe(path, context)
            },
            onSave = onSave@{
                if (!isOnTop) return@onSave // Enter в уходящем окне
                val existing = BookmarkDirectories.findOtherByPath(bookmarkDirectory.id, path)
                if (existing != null) { // добавили в другом окне mftlrs, пока это было открыто; введённое остаётся
                    context.showBookmarkExistsToast(existing)
                    return@onSave
                }
                val name = nameField.text.toString().trim()
                val defaultName = BookmarkDirectories.getDefaultName(path, context)
                val otherNames = BookmarkDirectories.getNames(context, exceptId = bookmarkDirectory.id)
                nameErrorRes = bookmarkNameError(name, defaultName, otherNames)
                if (nameErrorRes == null) {
                    BookmarkDirectories.replace(
                        bookmarkDirectory.copy(customName = customBookmarkName(name, defaultName), path = path),
                    )
                    close()
                }
            },
            onRemove = { open(RemoveBookmarkPage(bookmarkDirectory)) },
            onCancel = { close() },
        )
    }
}

@Composable
private fun EditBookmarkPageContent(
    nameField: TextFieldState,
    @StringRes nameErrorRes: Int?,
    path: String,
    buttonsInRow: Boolean,
    onPickDirectory: () -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.save), MftlrsChoiceRole.PRIMARY, onSave),
            MftlrsChoiceButton(stringResource(R.string.remove), MftlrsChoiceRole.DESTRUCTIVE, onRemove),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        MftlrsTextField(
            state = nameField,
            label = stringResource(R.string.navigation_edit_bookmark_directory_name),
            supportingText = nameErrorRes?.let { stringResource(it) }.orEmpty(), // пустая строка держит место
            isError = nameErrorRes != null,
            imeAction = ImeAction.Done,
            onImeAction = onSave,
        )
        MftlrsPickField(
            text = path,
            label = stringResource(R.string.navigation_edit_bookmark_directory_path),
            iconRes = R.drawable.directory_icon_white_24dp,
            onClick = onPickDirectory,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun EditBookmarkPagePreview(isDialog: Boolean, path: String) {
    PagePreview(
        title = stringResource(R.string.navigation_edit_bookmark_directory_title),
        isDialog = isDialog,
        hasCancel = true,
    ) {
        EditBookmarkPageContent(
            nameField = rememberTextFieldState("Фото 2026"),
            nameErrorRes = null,
            path = path,
            buttonsInRow = isDialog,
            onPickDirectory = {},
            onSave = {},
            onRemove = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun EditBookmarkPageSheetPreview() {
    EditBookmarkPagePreview(isDialog = false, path = "/storage/emulated/0/DCIM")
}

@PreviewLightDark
@Composable
private fun EditBookmarkPageDialogPreview() {
    EditBookmarkPagePreview(
        isDialog = true,
        path = "/storage/emulated/0/Documents/Projects/2026/Reports/Quarterly/Final/Signed/Archive/Originals",
    )
}
