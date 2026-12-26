/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// Сохранение файла для другого приложения поверх существующего: «Заменить “имя”?». «Заменить» отдаёт файл приложению.
// Без заголовка: вопрос с именем в однострочную шапку не влезает
@Parcelize
internal data class ReplacePage(val file: FileItem) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        ReplacePageContent(
            name = file.name,
            onReplace = {
                close()
                screen.replaceFile(file)
            },
            onCancel = { close() },
        )
    }
}

@Composable
private fun ReplacePageContent(name: String, onReplace: () -> Unit, onCancel: () -> Unit) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.replace), MftlrsChoiceRole.PRIMARY, onReplace),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
    ) {
        Text(
            text = stringResource(R.string.file_replace_message_format, name),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@PreviewLightDark
@Composable
private fun ReplacePagePreview() {
    PagePreview(title = null, isDialog = true, width = MFTLRS_QUESTION_DIALOG_WIDTH, hasCancel = true) {
        ReplacePageContent(name = "notes.txt", onReplace = {}, onCancel = {})
    }
}
