/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.RootBackAction
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsCheckboxRow
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsModal
import me.zhanghai.android.files.util.valueCompat

// «Назад» в корне — по настройке своей ширины окна (порог — как у панели мест): спросить, свернуть или закрыть.
// Вопрос — MftlrsChoice в MftlrsModal: в узком окне панель снизу, в широком — диалог по центру с «Запомнить выбор».
// Ставить раньше остальных BackHandler экрана: позже добавленный срабатывает первым
@Composable
internal fun FileListExitConfirmation(
    enabled: Boolean,
    windowInsets: Insets, // px
) {
    val activity = requireNotNull(LocalActivity.current)
    val isWide = LocalConfiguration.current.isPersistentNavigation
    val setting = if (isWide) Settings.ROOT_BACK_ACTION_WIDE else Settings.ROOT_BACK_ACTION_NARROW
    val action by setting.observeAsState(setting.valueCompat)
    var visible by rememberSaveable { mutableStateOf(false) }

    val close: () -> Unit = { activity.finishAndRemoveTask() } // и убрать из недавних
    val minimize: () -> Unit = {
        visible = false
        activity.moveTaskToBack(true)
    }

    // Сворачиваем сами, а не отдаём «Назад» системе: она сворачивает только задачу, открытую из лаунчера,
    // а окно из «Открыть в новом окне» и ярлыка закрыла бы
    BackHandler(enabled) {
        when (action) {
            RootBackAction.ASK -> visible = true
            RootBackAction.MINIMIZE -> minimize()
            RootBackAction.CLOSE -> close()
        }
    }

    MftlrsModal(
        visible = visible,
        isWide = isWide,
        onDismissRequest = { visible = false },
        windowInsets = windowInsets,
    ) {
        ExitChoice(
            canRemember = isWide,
            onClose = { shouldRemember ->
                if (shouldRemember) Settings.ROOT_BACK_ACTION_WIDE.putValue(RootBackAction.CLOSE)
                close()
            },
            onMinimize = { shouldRemember ->
                if (shouldRemember) Settings.ROOT_BACK_ACTION_WIDE.putValue(RootBackAction.MINIMIZE)
                minimize()
            },
            onCancel = { visible = false },
        )
    }
}

// Флажок «Запомнить выбор» — только в широком окне: запоминается настройка широкого окна. «Отмена» его не учитывает
@Composable
private fun ExitChoice(
    canRemember: Boolean,
    onClose: (shouldRemember: Boolean) -> Unit,
    onMinimize: (shouldRemember: Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    var shouldRemember by rememberSaveable { mutableStateOf(false) }

    MftlrsChoice(
        title = stringResource(R.string.file_list_exit_title, stringResource(R.string.app_name)),
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.PRIMARY) {
                onClose(canRemember && shouldRemember)
            },
            MftlrsChoiceButton(stringResource(R.string.file_list_exit_minimize), MftlrsChoiceRole.SECONDARY) {
                onMinimize(canRemember && shouldRemember)
            },
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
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
