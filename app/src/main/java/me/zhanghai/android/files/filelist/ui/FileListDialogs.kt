/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.DeleteMessage
import me.zhanghai.android.files.filelist.FileListDialog
import me.zhanghai.android.files.filelist.FileListPermissionDialog
import me.zhanghai.android.files.filelist.FileListViewModel
import me.zhanghai.android.files.filelist.data.FileItemSet
import me.zhanghai.android.files.filelist.deleteMessage
import me.zhanghai.android.files.fileproperties.FilePropertiesDialog

// Диалоги главного экрана, были DialogFragment в filelist. Какой показан — FileListUiState.dialog,
// результат — во FileListViewModel. «Назад» и тап вне диалога — закрыть без действия. Окна с полем имени
// (переименование, «Перейти к…», архив) — уже страницы в windowStack (filelist/ui/page/)
@Composable
internal fun FileListDialogHost(dialog: FileListDialog, viewModel: FileListViewModel) {
    val dismiss = { viewModel.dismissDialog() }
    // Новый диалог — новое состояние, даже если прежний не успел уйти из композиции
    key(dialog) {
        when (dialog) {
            is FileListDialog.ConfirmDeleteFiles ->
                ConfirmDialog(
                    message = deleteMessageText(dialog.files),
                    onConfirm = {
                        dismiss()
                        viewModel.deleteFiles(dialog.files)
                    },
                    onDismissRequest = dismiss,
                )
            is FileListDialog.ConfirmReplaceFile ->
                ConfirmDialog(
                    message = stringResource(R.string.file_replace_message_format, dialog.file.name),
                    onConfirm = {
                        dismiss()
                        viewModel.replaceFile(dialog.file)
                    },
                    onDismissRequest = dismiss,
                )
            is FileListDialog.OpenApk -> OpenApkDialog(dialog.file, viewModel)
            is FileListDialog.Properties -> FilePropertiesDialog(
                file = dialog.file,
                onDismissRequest = dismiss,
                onNavigateToSymbolicLinkTarget = { viewModel.navigateToSymbolicLinkTarget(it) },
            )
        }
    }
}

// Объяснение перед запросом разрешения; «Отмена», «Назад» и тап вне диалога — shouldRequest = false
@Composable
internal fun FileListPermissionDialogHost(
    dialog: FileListPermissionDialog,
    onResult: (shouldRequest: Boolean) -> Unit,
) {
    ConfirmDialog(
        message = stringResource(dialog.messageRes),
        confirmText = stringResource(dialog.confirmRes),
        onConfirm = { onResult(true) },
        onDismissRequest = { onResult(false) },
    )
}

@Composable
private fun OpenApkDialog(file: FileItem, viewModel: FileListViewModel) {
    val dismiss = { viewModel.dismissDialog() }
    AlertDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    dismiss()
                    viewModel.installApk(file)
                },
            ) { Text(stringResource(R.string.install)) }
        },
        // «Отмена» и «Просмотр» — слева от «Установить», как было: два главных действия рядом
        dismissButton = {
            Row {
                TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) }
                TextButton(
                    onClick = {
                        dismiss()
                        viewModel.viewApk(file)
                    },
                ) { Text(stringResource(R.string.view)) }
            }
        },
        text = { Text(stringResource(R.string.file_open_apk_message)) },
    )
}

@Composable
private fun ConfirmDialog(
    message: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    confirmText: String = stringResource(android.R.string.ok),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText) } },
        dismissButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(android.R.string.cancel)) }
        },
        text = { Text(message) },
    )
}

@Composable
private fun deleteMessageText(files: FileItemSet): String =
    when (val message = deleteMessage(files)) {
        is DeleteMessage.One -> stringResource(message.formatRes, message.name)
        is DeleteMessage.Many -> pluralStringResource(message.formatRes, message.count, message.count)
    }
