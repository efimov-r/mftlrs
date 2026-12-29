/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.tooling.preview.PreviewLightDark
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageInputContent
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.showToast

// «Добавить закладку» — в меню папки, в ⋮ и «+» в «Закладках папок»: имя выделено целиком, ввод заменяет его. Папка уже в
// закладках — окно не открывать, а показать showBookmarkExistsToast
@Parcelize
internal data class AddBookmarkPage(
    private val path: @WriteWith<ParcelableParceler> Path,
    private val hasToast: Boolean, // false — новая закладка сразу видна в списке под окном
) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_action_add_bookmark)

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val defaultName = rememberMftlrsPageObject("defaultName") { BookmarkDirectories.getDefaultName(path, context) }
        val nameField = rememberMftlrsPageTextFieldState("name", defaultName, TextRange(0, defaultName.length))

        MftlrsPageInput(
            state = nameField,
            confirmText = stringResource(R.string.navigation_add_bookmark_directory_add),
            onConfirm = onConfirm@{
                val existing = BookmarkDirectories.findByPath(path)
                if (existing != null) { // добавили в другом окне mftlrs, пока это было открыто
                    context.showBookmarkExistsToast(existing)
                    return@onConfirm null
                }
                val name = nameField.text.toString().trim()
                val errorRes = bookmarkNameError(name, defaultName, BookmarkDirectories.getNames(context))
                if (errorRes == null) {
                    BookmarkDirectories.add(BookmarkDirectory(customBookmarkName(name, defaultName), path))
                    if (hasToast) context.showToast(R.string.file_add_bookmark_success)
                }
                errorRes
            },
        )
    }
}

@Composable
private fun AddBookmarkPagePreview(isDialog: Boolean, errorRes: Int?) {
    PagePreview(
        title = stringResource(R.string.file_list_action_add_bookmark),
        isDialog = isDialog,
        hasCancel = true,
    ) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("Download"),
            errorRes = errorRes,
            confirmText = stringResource(R.string.navigation_add_bookmark_directory_add),
            onConfirm = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun AddBookmarkPageSheetPreview() {
    AddBookmarkPagePreview(isDialog = false, errorRes = null)
}

@PreviewLightDark
@Composable
private fun AddBookmarkPageErrorPreview() {
    AddBookmarkPagePreview(isDialog = true, errorRes = R.string.navigation_bookmark_directory_name_error_exists)
}
