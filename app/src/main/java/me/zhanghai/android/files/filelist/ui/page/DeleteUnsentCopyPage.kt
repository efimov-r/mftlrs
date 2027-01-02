/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobProgresses
import me.zhanghai.android.files.filejob.UploadCopies
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// «Удалить копию» на островке: правки другого приложения, которые не попали в сам файл (на сервер, в закрытую папку),
// больше нигде не лежат. Отправили или удалили в другом месте (уведомление, другое окно) — окно закрывается само
@Parcelize
internal data class DeleteUnsentCopyPage(
    val copyId: Int,
    val fileName: String,
    val isIncomplete: Boolean, // на телефоне не хватило места
) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.unsent_copy_delete_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val isUnsent by remember(copyId) { FileJobProgresses.isUnsent(copyId) }
            .collectAsStateWithLifecycle(initialValue = true)
        LaunchedEffect(isUnsent) { if (!isUnsent) close() }

        DeleteUnsentCopyPageContent(
            fileName = fileName,
            text = stringResource(
                if (isIncomplete) R.string.unsent_copy_no_space_text else R.string.unsent_copy_text
            ),
            buttonsInRow = isWide,
            onDelete = {
                UploadCopies.delete(copyId)
                close()
            },
            onCancel = { close() },
        )
    }
}

@Composable
private fun DeleteUnsentCopyPageContent(
    fileName: String,
    text: String,
    buttonsInRow: Boolean,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(
                stringResource(R.string.unsent_copy_delete), MftlrsChoiceRole.DESTRUCTIVE, onDelete,
            ),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Text(text = fileName, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun DeleteUnsentCopyPagePreview() {
    PagePreview(
        title = stringResource(R.string.unsent_copy_delete_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        DeleteUnsentCopyPageContent(
            fileName = "notes.txt",
            text = stringResource(R.string.unsent_copy_text),
            buttonsInRow = false,
            onDelete = {},
            onCancel = {},
        )
    }
}
