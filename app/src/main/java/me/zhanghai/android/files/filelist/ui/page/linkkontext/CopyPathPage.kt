/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.linkkontext

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.mftlrsPressedColor
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_SHEET_WIDTH
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.util.ParcelableParceler

// Ширина диалога «Копировать путь»: длинные пути — в широком окне диалог не сжимается по тексту
private val DIALOG_WIDTH = 480.dp

// «Копировать путь» у рабочей ссылки: путь ссылки и путь цели — каждый на своей кнопке-блоке во всю ширину, нажатие
// копирует его и закрывает окно
@Parcelize
internal data class CopyPathPage(
    val linkPath: @WriteWith<ParcelableParceler> Path,
    val targetPath: @WriteWith<ParcelableParceler> Path,
) : MftlrsPage {
    override val dialogWidth: Dp
        get() = DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_copy_path_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val copy = { path: Path ->
            screen.copyPathToClipboard(path)
            close()
        }

        CopyPathPageContent(
            linkPath = linkPath.toUserFriendlyString(),
            targetPath = targetPath.toUserFriendlyString(),
            onCopyLinkPath = { copy(linkPath) },
            onCopyTargetPath = { copy(targetPath) },
            onCancel = { close() },
        )
    }
}

@Composable
private fun CopyPathPageContent(
    linkPath: String,
    targetPath: String,
    onCopyLinkPath: () -> Unit,
    onCopyTargetPath: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
    ) {
        CopyPathButton(
            label = stringResource(R.string.file_list_copy_path_link_path),
            clickLabel = stringResource(R.string.file_list_copy_path_action_link_path),
            path = linkPath,
            onClick = onCopyLinkPath,
        )
        CopyPathButton(
            label = stringResource(R.string.file_list_copy_path_target_path),
            clickLabel = stringResource(R.string.file_list_copy_path_action_target_path),
            path = targetPath,
            onClick = onCopyTargetPath,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

// Блок в рамке: подпись мелко, путь целиком (с переносом), справа значок копирования; нажимается целиком
@Composable
private fun CopyPathButton(
    label: String,
    clickLabel: String, // «Скопировать путь ссылки» — описание значка
    path: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = CardDefaults.outlinedCardColors()

    OutlinedCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = colors.copy(containerColor = mftlrsPressedColor(colors.containerColor, interactionSource)),
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    text = path,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(
                painter = painterResource(R.drawable.copy_icon_control_normal_24dp),
                contentDescription = clickLabel, // TalkBack: подпись, путь и «Скопировать путь ссылки»
                modifier = Modifier.padding(start = MFTLRS_ICON_TEXT_GAP),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CopyPathPagePreview(isDialog: Boolean) {
    PagePreview(
        title = stringResource(R.string.file_list_copy_path_title),
        isDialog = isDialog,
        width = if (isDialog) DIALOG_WIDTH else PAGE_PREVIEW_SHEET_WIDTH,
        hasCancel = true,
    ) {
        CopyPathPageContent(
            linkPath = "/data/local/tmp/links/very_long_link_name_to_the_project_documents",
            targetPath = "/data/local/tmp/projects/2026/november/documents/drafts/final_version_with_comments",
            onCopyLinkPath = {},
            onCopyTargetPath = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun CopyPathPageSheetPreview() {
    CopyPathPagePreview(isDialog = false)
}

@PreviewLightDark
@Composable
private fun CopyPathPageDialogPreview() {
    CopyPathPagePreview(isDialog = true)
}
