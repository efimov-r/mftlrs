/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.linkkontext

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
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.symbolicLinkTargetDisplayPath
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// Тап по ссылке, к цели которой нет доступа (без root — /data и др.): ссылка не битая, удалить не предлагаем — одна
// «Закрыть». «Перейти к цели» — в меню ссылки
@Parcelize
internal data class LinkAccessDeniedPage(val file: FileItem) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_link_access_denied_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        LinkAccessDeniedPageContent(
            name = file.name,
            target = file.symbolicLinkTargetDisplayPath(file.symbolicLinkTarget.orEmpty()),
            onClose = { close() },
        )
    }
}

@Composable
private fun LinkAccessDeniedPageContent(
    name: String,
    target: String, // полный путь цели
    onClose: () -> Unit,
) {
    MftlrsChoice(buttons = listOf(MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.CANCEL, onClose))) {
        Text(
            text = stringResource(R.string.file_list_link_access_denied_message_format, name, target),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun LinkAccessDeniedPagePreview() {
    PagePreview(
        title = stringResource(R.string.file_list_link_access_denied_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        LinkAccessDeniedPageContent(
            name = "link_settings",
            target = "/data/data/com.android.settings/files",
            onClose = {},
        )
    }
}
