/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.fileaction.OpenFileAsDialogActivity
import me.zhanghai.android.files.fileaction.OpenFileAsDialogFragment
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.startActivitySafe

// Тап по файлу, для которого на устройстве нет приложения. «Открыть как…» — открыть его как текст, картинку и т. п.
@Parcelize
internal data class NoAppPage(
    val path: @WriteWith<ParcelableParceler> Path, // у файла из архива — распакованная копия
    val uri: Uri, // адрес, с которым не открылось
) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_no_app_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current

        NoAppPageContent(
            name = path.name,
            onOpenAs = {
                context.startActivitySafe(
                    OpenFileAsDialogActivity::class.createIntent().putArgs(OpenFileAsDialogFragment.Args(path, uri)),
                )
                close()
            },
            onClose = { close() },
        )
    }
}

@Composable
private fun NoAppPageContent(
    name: String,
    onOpenAs: () -> Unit,
    onClose: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.file_open_as_title), MftlrsChoiceRole.PRIMARY, onOpenAs),
            MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.CANCEL, onClose),
        ),
    ) {
        Text(
            text = stringResource(R.string.file_list_no_app_message_format, name),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun NoAppPagePreview() {
    PagePreview(
        title = stringResource(R.string.file_list_no_app_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        NoAppPageContent(name = "Отчёт за год.docx", onOpenAs = {}, onClose = {})
    }
}
