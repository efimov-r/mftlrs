/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.util.ParcelableParceler

// Ширина диалога «Копировать путь»: длинные пути — в широком окне диалог не сжимается по тексту
internal val COPY_PATH_DIALOG_WIDTH = 480.dp

// «Копировать путь» у рабочей ссылки: путь ссылки и путь цели — каждый на своей кнопке-блоке во всю ширину, нажатие
// копирует его и закрывает окно
@Parcelize
internal data class CopyPathPage(
    val linkPath: @WriteWith<ParcelableParceler> Path,
    val targetPath: @WriteWith<ParcelableParceler> Path,
) : MftlrsPage {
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

        MftlrsChoice(
            buttons = listOf(
                MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL) { close() },
            ),
        ) {
            CopyPathButton(
                label = stringResource(R.string.file_list_copy_path_link_path),
                clickLabel = stringResource(R.string.file_list_copy_path_action_link_path),
                path = linkPath,
                onCopy = copy,
            )
            CopyPathButton(
                label = stringResource(R.string.file_list_copy_path_target_path),
                clickLabel = stringResource(R.string.file_list_copy_path_action_target_path),
                path = targetPath,
                onCopy = copy,
                modifier = Modifier.padding(bottom = 8.dp),
            )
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
