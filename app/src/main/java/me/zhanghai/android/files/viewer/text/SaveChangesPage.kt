/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// Ответы вопроса — даёт TextEditorFragment: текст — в его поле. isFileMaybeBroken — прошлая запись оборвалась
@Immutable
internal data class SaveChanges(
    val isFileMaybeBroken: Boolean,
    val onSave: () -> Unit,
    val onDiscard: () -> Unit,
)

internal val LocalSaveChanges = staticCompositionLocalOf<SaveChanges> {
    error("LocalSaveChanges не задан: страница вне редактора")
}

// Выход из редактора с несохранёнными правками — вопрос по центру в любом окне. «Назад» и тап мимо — остаться. Ширина
// в широком окне — обычная, не MFTLRS_QUESTION_DIALOG_WIDTH: три кнопки в ряд там не влезают
@Parcelize
internal data class SaveChangesPage(private val fileName: String) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.text_editor_save_changes_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val saveChanges = LocalSaveChanges.current

        SaveChangesPageContent(
            fileName = fileName,
            isFileMaybeBroken = saveChanges.isFileMaybeBroken,
            buttonsInRow = isWide,
            onSave = saveChanges.onSave,
            onDiscard = saveChanges.onDiscard,
            onCancel = { close() },
        )
    }
}

@Composable
private fun SaveChangesPageContent(
    fileName: String,
    isFileMaybeBroken: Boolean,
    buttonsInRow: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.save), MftlrsChoiceRole.PRIMARY, onSave),
            MftlrsChoiceButton(
                stringResource(R.string.text_editor_dont_save), MftlrsChoiceRole.DESTRUCTIVE, onDiscard,
            ),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Text(text = fileName, style = MaterialTheme.typography.bodyLarge)
        if (isFileMaybeBroken) {
            Text(
                text = stringResource(R.string.text_editor_file_maybe_broken_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun SaveChangesPagePreview() {
    PagePreview(
        title = stringResource(R.string.text_editor_save_changes_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        SaveChangesPageContent(
            fileName = "notes.txt",
            isFileMaybeBroken = true,
            buttonsInRow = false,
            onSave = {},
            onDiscard = {},
            onCancel = {},
        )
    }
}
