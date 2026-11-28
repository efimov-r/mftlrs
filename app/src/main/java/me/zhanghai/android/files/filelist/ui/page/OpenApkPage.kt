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

// Тап по APK при настройке «Действие для APK» = «Спрашивать»: заголовок — имя файла, «Установить» (установщик Android),
// «Просмотр» (APK как архив), «Отмена»
@Parcelize
internal data class OpenApkPage(val file: FileItem) : MftlrsPage {
    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = file.name

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        OpenApkPageContent(
            onInstall = {
                close()
                screen.installApk(file)
            },
            onView = {
                close()
                screen.viewApk(file)
            },
            onCancel = { close() },
        )
    }
}

@Composable
private fun OpenApkPageContent(onInstall: () -> Unit, onView: () -> Unit, onCancel: () -> Unit) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.install), MftlrsChoiceRole.PRIMARY, onInstall),
            MftlrsChoiceButton(stringResource(R.string.view), MftlrsChoiceRole.SECONDARY, onView),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
    ) {
        Text(
            text = stringResource(R.string.file_open_apk_message),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun OpenApkPagePreview() {
    PagePreview(title = "app-release.apk", isDialog = true, width = MFTLRS_QUESTION_DIALOG_WIDTH, hasCancel = true) {
        OpenApkPageContent(onInstall = {}, onView = {}, onCancel = {})
    }
}
