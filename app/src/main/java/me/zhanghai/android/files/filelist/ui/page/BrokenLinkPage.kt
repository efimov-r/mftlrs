/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.resolveSymbolicLinkTarget
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.data.fileItemSetOf
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope

// Тап по битой ссылке: что не так и «Удалить ссылку» — вместо системного «Открыть с» для inode/symlink. Внутри архива
// удалить нельзя — одна «Закрыть»
@Parcelize
internal data class BrokenLinkPage(val file: FileItem) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_broken_link_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val target = file.path.resolveSymbolicLinkTarget(file.symbolicLinkTarget.orEmpty()).toUserFriendlyString()
        val buttons = if (file.path.fileSystem.isReadOnly) {
            listOf(MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.CANCEL) { close() })
        } else {
            listOf(
                MftlrsChoiceButton(stringResource(R.string.file_list_broken_link_delete), MftlrsChoiceRole.PRIMARY) {
                    screen.deleteFiles(fileItemSetOf(file))
                    close()
                },
                MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL) { close() },
            )
        }

        MftlrsChoice(buttons = buttons) {
            Text(
                text = stringResource(R.string.file_list_broken_link_message_format, file.name, target),
                modifier = Modifier.padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
