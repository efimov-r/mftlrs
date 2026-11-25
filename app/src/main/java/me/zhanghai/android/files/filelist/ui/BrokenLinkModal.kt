/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.resolveSymbolicLinkTarget
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsModal

// Тап по битой ссылке: что не так и «Удалить ссылку» — вместо системного «Открыть с» для inode/symlink.
// Всегда в композиции, file == null — скрыто: иначе нижняя панель исчезала бы без анимации ухода
@Composable
internal fun FileListBrokenLinkModal(
    file: FileItem?,
    windowInsets: Insets, // px
    onDelete: (FileItem) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val isWide = LocalConfiguration.current.isPersistentNavigation
    // Уезжает со старым текстом, а не пустым
    val lastShown = remember { arrayOf(file) }
    if (file != null) lastShown[0] = file
    val shownFile = lastShown[0]

    MftlrsModal(
        visible = file != null,
        isWide = isWide,
        onDismissRequest = onDismissRequest,
        windowInsets = windowInsets,
    ) {
        if (shownFile != null) {
            BrokenLinkChoice(
                file = shownFile,
                onDelete = { onDelete(shownFile) },
                onDismissRequest = onDismissRequest,
            )
        }
    }
}

@Composable
private fun BrokenLinkChoice(
    file: FileItem,
    onDelete: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val target = file.path.resolveSymbolicLinkTarget(file.symbolicLinkTarget.orEmpty()).toUserFriendlyString()
    val buttons = if (file.path.fileSystem.isReadOnly) { // внутри архива удалить нельзя
        listOf(MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.CANCEL, onDismissRequest))
    } else {
        listOf(
            MftlrsChoiceButton(stringResource(R.string.file_list_broken_link_delete), MftlrsChoiceRole.PRIMARY, onDelete),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onDismissRequest),
        )
    }

    MftlrsChoice(
        title = stringResource(R.string.file_list_broken_link_title),
        buttons = buttons,
    ) {
        Text(
            text = stringResource(R.string.file_list_broken_link_message_format, file.name, target),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}