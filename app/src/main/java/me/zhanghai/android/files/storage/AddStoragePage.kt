/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.asDocumentTreeUriOrNull
import me.zhanghai.android.files.file.takePersistablePermission
import me.zhanghai.android.files.ui.compose.MftlrsNavigationArrow
import me.zhanghai.android.files.ui.compose.MftlrsTextRow
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.startActivitySafe

// «Добавить хранилище…» — страница со списком типов и пояснениями (из списка «Хранилища» и панели мест). Папка — системный
// выбор, добавлена — назад; серверы — прежние формы, страница сразу возвращается назад, чтобы после сохранения не
// нажимать «Назад». Android/data и obb, SD и USB — постоянные записи, здесь их нет
@Parcelize
internal data object AddStoragePage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.storage_add_storage_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val openDocumentTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val treeUri = uri?.asDocumentTreeUriOrNull() ?: return@rememberLauncherForActivityResult
            treeUri.takePersistablePermission()
            Storages.addOrReplace(DocumentTree(null, null, treeUri))
            back()
        }

        MftlrsChildPageContent {
            AddStoragePageContent { type ->
                val intent = type.createIntent()
                if (intent == null) {
                    openDocumentTree.launchSafe(null, context)
                } else {
                    context.startActivitySafe(intent)
                    back()
                }
            }
        }
    }
}

private enum class AddStorageType(
    @DrawableRes val iconRes: Int,
    @StringRes val titleRes: Int,
    @StringRes val summaryRes: Int,
) {
    DOCUMENT_TREE(
        R.drawable.directory_icon_white_24dp, R.string.storage_add_storage_document_tree,
        R.string.storage_add_storage_document_tree_summary,
    ),
    FTP(
        R.drawable.computer_icon_white_24dp, R.string.storage_add_storage_ftp_server,
        R.string.storage_add_storage_ftp_server_summary,
    ),
    SFTP(
        R.drawable.computer_icon_white_24dp, R.string.storage_add_storage_sftp_server,
        R.string.storage_add_storage_sftp_server_summary,
    ),
    SMB(
        R.drawable.computer_icon_white_24dp, R.string.storage_add_storage_smb_server,
        R.string.storage_add_storage_smb_server_summary,
    ),
    WEBDAV(
        R.drawable.computer_icon_white_24dp, R.string.storage_add_storage_webdav_server,
        R.string.storage_add_storage_webdav_server_summary,
    );

    // Форма сервера; null — папка через системный выбор
    fun createIntent(): Intent? =
        when (this) {
            DOCUMENT_TREE -> null
            FTP -> EditFtpServerActivity::class.createIntent().putArgs(EditFtpServerFragment.Args())
            SFTP -> EditSftpServerActivity::class.createIntent().putArgs(EditSftpServerFragment.Args())
            SMB -> AddLanSmbServerActivity::class.createIntent()
            WEBDAV -> EditWebDavServerActivity::class.createIntent().putArgs(EditWebDavServerFragment.Args())
        }
}

@Composable
private fun AddStoragePageContent(onSelect: (AddStorageType) -> Unit) {
    for (type in AddStorageType.entries) {
        MftlrsTextRow(
            text = stringResource(type.titleRes),
            onClick = { onSelect(type) },
            supportingText = stringResource(type.summaryRes),
            leading = {
                Icon(
                    painter = painterResource(type.iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailing = { MftlrsNavigationArrow() },
        )
    }
}

@PreviewLightDark
@Composable
private fun AddStoragePagePreview() {
    PagePreview(title = stringResource(R.string.storage_add_storage_title), isDialog = false, hasBack = true) {
        Column { AddStoragePageContent {} }
    }
}
