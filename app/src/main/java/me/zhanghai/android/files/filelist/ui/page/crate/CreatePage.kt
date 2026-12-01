/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.crate

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.canCreateSymbolicLinksIn
import me.zhanghai.android.files.ui.compose.MftlrsFilledTonalButton
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.ParcelableParceler

// «+»: что создать в directory — «Файл», «Папка» или «Ссылка» (если здесь ссылки можно создавать). Следующая страница
// приезжает сбоку. «✕» в шапке диалога — своей «Отмены» нет
@Parcelize
internal data class CreatePage(val directory: @WriteWith<ParcelableParceler> Path) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.file_list_action_create)

    @Composable
    override fun MftlrsPageScope.Content() {
        CreatePageContent(
            canCreateLink = canCreateSymbolicLinksIn(directory),
            onCreateFile = { open(CreateNamePage(isDirectory = false)) },
            onCreateDirectory = { open(CreateNamePage(isDirectory = true)) },
            onCreateLink = { open(CreateLinkPage(directory)) },
        )
    }
}

@Composable
private fun CreatePageContent(
    canCreateLink: Boolean,
    onCreateFile: () -> Unit,
    onCreateDirectory: () -> Unit,
    onCreateLink: () -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(horizontal = MFTLRS_SIDE_PADDING)
            .testTag("createPanel"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChoiceTile(
            titleRes = R.string.file_list_action_create_file,
            iconRes = R.drawable.file_icon_white_24dp,
            modifier = Modifier.weight(1f),
            onClick = onCreateFile,
        )
        ChoiceTile(
            titleRes = R.string.file_list_action_create_directory,
            iconRes = R.drawable.directory_icon_white_24dp,
            modifier = Modifier.weight(1f),
            onClick = onCreateDirectory,
        )
        if (canCreateLink) {
            ChoiceTile(
                titleRes = R.string.file_list_action_create_link,
                iconRes = R.drawable.link_icon_control_normal_24dp,
                modifier = Modifier.weight(1f),
                onClick = onCreateLink,
            )
        }
    }
}

@Composable
private fun ChoiceTile(
    @StringRes titleRes: Int,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    MftlrsFilledTonalButton(
        onClick = onClick,
        modifier = modifier.height(96.dp),
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(8.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(titleRes),
                modifier = Modifier.padding(top = 8.dp),
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun CreatePageSheetPreview() {
    PagePreview(title = stringResource(R.string.file_list_action_create), isDialog = false) {
        CreatePageContent(canCreateLink = true, onCreateFile = {}, onCreateDirectory = {}, onCreateLink = {})
    }
}

// Ссылки здесь создавать нельзя (папка пользователя)
@PreviewLightDark
@Composable
private fun CreatePageDialogPreview() {
    PagePreview(title = stringResource(R.string.file_list_action_create), isDialog = true) {
        CreatePageContent(canCreateLink = false, onCreateFile = {}, onCreateDirectory = {}, onCreateLink = {})
    }
}
