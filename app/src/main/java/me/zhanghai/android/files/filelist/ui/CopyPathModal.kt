/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.FileListDialog
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsModal

private val DIALOG_MIN_WIDTH = 480.dp // длинные пути: в широком окне диалог не сжимается по тексту

// «Копировать путь» у ссылки: путь ссылки и путь цели — каждый на своей кнопке-блоке во всю ширину, нажатие копирует
// его. Всегда в композиции, dialog == null — скрыто: иначе нижняя панель исчезала бы без анимации ухода
@Composable
internal fun FileListCopyPathModal(
    dialog: FileListDialog.CopyPath?,
    windowInsets: Insets, // px
    onCopy: (Path) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val isWide = LocalConfiguration.current.isPersistentNavigation
    // Уезжает со старым текстом, а не пустым
    val lastShown = remember { arrayOf(dialog) }
    if (dialog != null) lastShown[0] = dialog
    val shownDialog = lastShown[0]

    MftlrsModal(
        visible = dialog != null,
        isWide = isWide,
        onDismissRequest = onDismissRequest,
        windowInsets = windowInsets,
        dialogMinWidth = DIALOG_MIN_WIDTH,
        isDialogFullScreen = true, // длинные пути: в альбомной ориентации телефона — во всю высоту экрана
    ) {
        if (shownDialog != null) {
            MftlrsChoice(
                title = stringResource(R.string.file_list_copy_path_title),
                buttons = listOf(
                    MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onDismissRequest),
                ),
            ) {
                CopyPathButton(
                    label = stringResource(R.string.file_list_copy_path_link_path),
                    clickLabel = stringResource(R.string.file_list_copy_path_action_link_path),
                    path = shownDialog.linkPath,
                    onCopy = onCopy,
                )
                CopyPathButton(
                    label = stringResource(R.string.file_list_copy_path_target_path),
                    clickLabel = stringResource(R.string.file_list_copy_path_action_target_path),
                    path = shownDialog.targetPath,
                    onCopy = onCopy,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
    }
}

// Блок в рамке: подпись мелко, путь целиком (с переносом), справа значок копирования; нажимается целиком
@Composable
private fun CopyPathButton(
    label: String,
    clickLabel: String, // «Скопировать путь ссылки» — описание значка
    path: Path,
    onCopy: (Path) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        onClick = { onCopy(path) },
        modifier = modifier.fillMaxWidth(),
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
                    text = path.toUserFriendlyString(),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(
                painter = painterResource(R.drawable.copy_icon_control_normal_24dp),
                contentDescription = clickLabel, // TalkBack: подпись, путь и «Скопировать путь ссылки»
                modifier = Modifier.padding(start = 12.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}