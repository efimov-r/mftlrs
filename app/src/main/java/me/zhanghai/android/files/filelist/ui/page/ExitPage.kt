/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.RootBackAction
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsCheckboxRow
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState

// «Закрыть mftlrs?» — «Назад» в корне (когда спрашивать — FileListExitConfirmation). Флажок «Запомнить выбор» — только в
// широком окне: запоминается настройка широкого окна; «Отмена» его не учитывает. Сворачиваем сами, а не отдаём «Назад»
// системе: она сворачивает только задачу, открытую из лаунчера, а окно из «Открыть в новом окне» и ярлыка закрыла бы
@Parcelize
internal data object ExitPage : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_exit_title, stringResource(R.string.app_name))

    @Composable
    override fun MftlrsPageScope.Content() {
        val activity = requireNotNull(LocalActivity.current)
        var shouldRemember by rememberMftlrsPageState("shouldRemember") { false }
        val canRemember = isWide
        val saveChoice = { action: RootBackAction ->
            if (canRemember && shouldRemember) Settings.ROOT_BACK_ACTION_WIDE.putValue(action)
        }

        MftlrsChoice(
            buttons = listOf(
                MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.PRIMARY) {
                    saveChoice(RootBackAction.CLOSE)
                    activity.finishAndRemoveTask() // и убрать из недавних
                },
                MftlrsChoiceButton(stringResource(R.string.file_list_exit_minimize), MftlrsChoiceRole.SECONDARY) {
                    saveChoice(RootBackAction.MINIMIZE)
                    close()
                    activity.moveTaskToBack(true)
                },
                MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL) { close() },
            ),
        ) {
            if (canRemember) {
                MftlrsCheckboxRow(
                    text = stringResource(R.string.file_list_exit_remember),
                    isChecked = shouldRemember,
                    horizontalPadding = 0.dp, // отступы — у MftlrsChoice
                    onCheckedChange = { shouldRemember = it },
                )
            }
        }
    }
}
