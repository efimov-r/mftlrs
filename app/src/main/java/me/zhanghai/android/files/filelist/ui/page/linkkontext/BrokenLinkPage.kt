/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.linkkontext

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.SymbolicLinkTargetProblem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.symbolicLinkTargetDisplayPath
import me.zhanghai.android.files.filelist.data.fileItemSetOf
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// Тап по битой ссылке: что не так и «Удалить ссылку» — вместо системного «Открыть с» для inode/symlink. Внутри архива
// удалить нельзя — одна «Закрыть». Текст — по причине: цели нет, она вне архива, ссылки по кругу
@Parcelize
internal data class BrokenLinkPage(val file: FileItem) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_broken_link_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val target = file.symbolicLinkTargetDisplayPath(file.symbolicLinkTarget.orEmpty())

        BrokenLinkPageContent(
            messageRes = brokenLinkMessageRes(file.symbolicLinkTargetProblem),
            name = file.name,
            target = target,
            canDelete = !file.path.fileSystem.isReadOnly,
            onDelete = {
                screen.deleteFiles(fileItemSetOf(file))
                close()
            },
            onCancel = { close() },
        )
    }
}

@StringRes
private fun brokenLinkMessageRes(problem: SymbolicLinkTargetProblem?): Int =
    when (problem) {
        SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE -> R.string.file_list_broken_link_outside_archive_message_format
        SymbolicLinkTargetProblem.LOOP -> R.string.file_list_broken_link_loop_message_format
        else -> R.string.file_list_broken_link_message_format
    }

@Composable
private fun BrokenLinkPageContent(
    @StringRes messageRes: Int, // формат: имя ссылки, цель
    name: String,
    target: String, // полный путь цели; вне архива — строка как записана
    canDelete: Boolean, // false — ФС только для чтения: одна «Закрыть»
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    val buttons = if (canDelete) {
        listOf(
            MftlrsChoiceButton(
                stringResource(R.string.file_list_broken_link_delete),
                MftlrsChoiceRole.DESTRUCTIVE,
                onDelete,
            ),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        )
    } else {
        listOf(MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.CANCEL, onCancel))
    }

    MftlrsChoice(buttons = buttons) {
        Text(
            text = stringResource(messageRes, name, target),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun BrokenLinkPagePreview() {
    PagePreview(
        title = stringResource(R.string.file_list_broken_link_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        BrokenLinkPageContent(
            messageRes = R.string.file_list_broken_link_message_format,
            name = "link_broken",
            target = "/data/local/tmp/test/missing",
            canDelete = true,
            onDelete = {},
            onCancel = {},
        )
    }
}

// Внутри архива: удалить нельзя; цель вне архива
@PreviewLightDark
@Composable
private fun BrokenLinkPageReadOnlyPreview() {
    PagePreview(
        title = stringResource(R.string.file_list_broken_link_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        BrokenLinkPageContent(
            messageRes = R.string.file_list_broken_link_outside_archive_message_format,
            name = "link_absolute",
            target = "/etc/hosts",
            canDelete = false,
            onDelete = {},
            onCancel = {},
        )
    }
}
