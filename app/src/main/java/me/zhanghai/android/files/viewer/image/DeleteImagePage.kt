/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.ui.compose.MftlrsRemoveQuestion
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.ParcelableParceler

// Удалить картинку path — даёт ImageViewerFragment
internal val LocalDeleteImage = staticCompositionLocalOf<(path: Path) -> Unit> {
    error("LocalDeleteImage не задан: страница вне просмотра картинок")
}

// «Удалить» в ⋮ просмотра картинок — вопрос по центру в любом окне: имя, папка, что удалённое не вернуть
@Parcelize
internal data class DeleteImagePage(private val path: @WriteWith<ParcelableParceler> Path) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.delete)

    @Composable
    override fun MftlrsPageScope.Content() {
        val deleteImage = LocalDeleteImage.current

        DeleteImagePageContent(
            name = path.name,
            location = path.parent?.toUserFriendlyString(),
            buttonsInRow = isWide,
            onDelete = {
                deleteImage(path)
                close()
            },
            onCancel = { close() },
        )
    }
}

@Composable
private fun DeleteImagePageContent(
    name: String,
    location: String?, // путь папки; null — неизвестна
    buttonsInRow: Boolean,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsRemoveQuestion(
        name = name,
        location = location,
        note = stringResource(R.string.file_delete_irreversible_note),
        removeText = stringResource(R.string.delete),
        buttonsInRow = buttonsInRow,
        onRemove = onDelete,
        onCancel = onCancel,
    )
}

// Экран просмотра всегда тёмный
@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DeleteImagePagePreview() {
    PagePreview(
        title = stringResource(R.string.delete),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        DeleteImagePageContent(
            name = "photo_2026-11-28.jpg",
            location = "/storage/emulated/0/DCIM/Camera",
            buttonsInRow = false,
            onDelete = {},
            onCancel = {},
        )
    }
}
