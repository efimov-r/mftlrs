/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.PermissionRationale
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// Объяснение перед запросом разрешения (стек FileListViewModel.permissionStack): шапка, зачем, кнопка запроса и
// «Не сейчас». Выходит само, поэтому по центру и в узком окне: панель снизу выезжала бы под палец. Тап мимо окно не
// закрывает — случайный отказ отложил бы вопрос; «Назад» — отказ
@Parcelize
internal data class PermissionRationalePage(val rationale: PermissionRationale) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isDismissibleOutside: Boolean
        get() = false

    @Composable
    override fun title(): String = stringResource(rationale.titleRes)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        PermissionRationalePageContent(
            messageRes = rationale.messageRes,
            confirmRes = rationale.confirmRes,
            onConfirm = { screen.onPermissionRationaleResult(rationale, true) },
            onCancel = { screen.onPermissionRationaleResult(rationale, false) },
        )
    }
}

@Composable
private fun PermissionRationalePageContent(
    @StringRes messageRes: Int,
    @StringRes confirmRes: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(confirmRes), MftlrsChoiceRole.PRIMARY, onConfirm),
            MftlrsChoiceButton(stringResource(R.string.permission_not_now), MftlrsChoiceRole.CANCEL, onCancel),
        ),
    ) {
        Text(
            text = stringResource(messageRes),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun PermissionRationalePageFilesPreview() {
    val rationale = PermissionRationale.ALL_FILES_ACCESS
    PagePreview(
        title = stringResource(rationale.titleRes),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        PermissionRationalePageContent(rationale.messageRes, rationale.confirmRes, onConfirm = {}, onCancel = {})
    }
}

@PreviewLightDark
@Composable
private fun PermissionRationalePageNotificationPreview() {
    val rationale = PermissionRationale.NOTIFICATION
    PagePreview(
        title = stringResource(rationale.titleRes),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        PermissionRationalePageContent(rationale.messageRes, rationale.confirmRes, onConfirm = {}, onCancel = {})
    }
}
