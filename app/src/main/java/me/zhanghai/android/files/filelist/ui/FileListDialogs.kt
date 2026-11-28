/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import me.zhanghai.android.files.filelist.FileListDialog
import me.zhanghai.android.files.filelist.FileListViewModel
import me.zhanghai.android.files.fileproperties.FilePropertiesDialog

// Диалоги главного экрана, ещё не ставшие страницами: какой показан — FileListUiState.dialog, результат — во
// FileListViewModel. «Назад» и тап вне диалога — закрыть без действия. Остальные окна — страницы в windowStack и
// permissionStack (filelist/ui/page/)
@Composable
internal fun FileListDialogHost(dialog: FileListDialog, viewModel: FileListViewModel) {
    // Новый диалог — новое состояние, даже если прежний не успел уйти из композиции
    key(dialog) {
        when (dialog) {
            is FileListDialog.Properties -> FilePropertiesDialog(
                file = dialog.file,
                onDismissRequest = { viewModel.dismissDialog() },
                onNavigateToSymbolicLinkTarget = { viewModel.navigateToSymbolicLinkTarget(it) },
            )
        }
    }
}
