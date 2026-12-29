/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.ui.compose.MftlrsRemoveQuestion
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// «Удалить» в правке закладки — вопрос: имя и папка сохранённой закладки, а не то, что сейчас в полях. Узкое окно —
// диалог по центру, панель правки на это время уходит; широкое — в том же диалоге. «Отмена», «Назад» и тап мимо — к
// правке со всем введённым; удалили — окно закрывается целиком
@Parcelize
internal data class RemoveBookmarkPage(private val bookmarkDirectory: BookmarkDirectory) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.navigation_remove_bookmark_directory_title)

    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true

    @Composable
    override fun MftlrsPageScope.Content() {
        RemoveBookmarkPageContent(
            name = bookmarkDirectory.getName(LocalContext.current),
            path = bookmarkDirectory.path.toUserFriendlyString(),
            buttonsInRow = isWide,
            onRemove = {
                BookmarkDirectories.remove(bookmarkDirectory)
                close()
            },
            onCancel = { back() },
        )
    }
}

@Composable
private fun RemoveBookmarkPageContent(
    name: String,
    path: String,
    buttonsInRow: Boolean,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsRemoveQuestion(
        name = name,
        location = path,
        note = stringResource(R.string.navigation_remove_bookmark_directory_note),
        removeText = stringResource(R.string.remove),
        buttonsInRow = buttonsInRow,
        onRemove = onRemove,
        onCancel = onCancel,
    )
}

@Composable
private fun RemoveBookmarkPagePreview(isWide: Boolean) {
    PagePreview(
        title = stringResource(R.string.navigation_remove_bookmark_directory_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasBack = isWide,
        hasCancel = true,
    ) {
        RemoveBookmarkPageContent(
            name = "Фото 2026",
            path = "/storage/emulated/0/DCIM",
            buttonsInRow = isWide,
            onRemove = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun RemoveBookmarkPageNarrowPreview() {
    RemoveBookmarkPagePreview(isWide = false)
}

@PreviewLightDark
@Composable
private fun RemoveBookmarkPageWidePreview() {
    RemoveBookmarkPagePreview(isWide = true)
}
