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
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.settings.ArchiveNameEncodings
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.ParcelableParceler

// Другая кодировка имён, пока архив извлекается, — вопрос поверх списка кодировок: извлечение закончится с прежними
// именами (ArchiveFileSystem). «Да» — сменить и закрыть, остальное — назад к списку. encoding: null — по умолчанию
@Parcelize
internal data class ChangeArchiveNameEncodingPage(
    private val directory: @WriteWith<ParcelableParceler> Path,
    private val encoding: String?,
) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.archive_name_encoding_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        ChangeArchiveNameEncodingPageContent(
            buttonsInRow = isWide,
            onChange = {
                ArchiveNameEncodings.setChoice(directory.archiveFile, encoding)
                close()
            },
            onLater = { back() },
        )
    }
}

@Composable
private fun ChangeArchiveNameEncodingPageContent(buttonsInRow: Boolean, onChange: () -> Unit, onLater: () -> Unit) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(android.R.string.yes), MftlrsChoiceRole.PRIMARY, onChange),
            MftlrsChoiceButton(stringResource(R.string.maybe_later), MftlrsChoiceRole.CANCEL, onLater),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Text(
            text = stringResource(R.string.archive_name_encoding_extracting_message),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@PreviewLightDark
@Composable
private fun ChangeArchiveNameEncodingPagePreview() {
    PagePreview(
        title = stringResource(R.string.archive_name_encoding_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        ChangeArchiveNameEncodingPageContent(buttonsInRow = false, onChange = {}, onLater = {})
    }
}
