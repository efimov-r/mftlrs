/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.name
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
// Enter — «Сохранить». Клавиатура сама не открывается: сюда приходят и сменить папку, и удалить. Имя пустое или как у
// папки — своего имени у закладки нет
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
        val nameField = rememberMftlrsPageTextFieldState("name", bookmarkDirectory.name)
        var path by rememberMftlrsPageState("path") { bookmarkDirectory.path }
        val pickDirectory = rememberLauncherForActivityResult(FileListActivity.OpenDirectoryContract()) { result ->
            result ?: return@rememberLauncherForActivityResult
            // В поле имя прежней папки — теперь новой; своё имя остаётся
            if (nameField.text.toString() == path.name) nameField.setTextAndPlaceCursorAtEnd(result.name)
            path = result
        }

        EditBookmarkPageContent(
            nameField = nameField,
            defaultName = path.name,
            path = path.toUserFriendlyString(),
            buttonsInRow = isWide,
            onPickDirectory = {
                focusManager.clearFocus()
                pickDirectory.launchSafe(path, context)
            },
            onSave = {
                if (isOnTop) { // Enter в уходящем окне
                    BookmarkDirectories.replace(bookmarkDirectory.withEdits(nameField.text.toString(), path))
                    close()
                }
            },
            onRemove = { open(RemoveBookmarkPage(bookmarkDirectory)) },
            onCancel = { close() },
        )
    }
}

private fun BookmarkDirectory.withEdits(name: String, path: Path): BookmarkDirectory =
    copy(customName = name.takeIf { it.isNotEmpty() && it != path.name }, path = path)

@Composable
private fun EditBookmarkPageContent(
    nameField: TextFieldState,
    defaultName: String,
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
            placeholder = defaultName,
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
            defaultName = "DCIM",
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
