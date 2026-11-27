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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.graphics.Insets
import me.zhanghai.android.files.filelist.ui.page.ExitPage
import me.zhanghai.android.files.settings.RootBackAction
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.ui.page.isMftlrsWideWindow
import me.zhanghai.android.files.util.valueCompat

// «Назад» в корне — по настройке своей ширины окна: спросить (ExitPage в stack), свернуть или закрыть. Ставить раньше
// остальных BackHandler экрана: позже добавленный срабатывает первым
@Composable
internal fun FileListExitConfirmation(
    enabled: Boolean,
    stack: MftlrsPageStack,
    windowInsets: Insets, // px
    imeInset: Int, // px
) {
    val activity = requireNotNull(LocalActivity.current)
    val isWide = LocalConfiguration.current.isMftlrsWideWindow
    val setting = if (isWide) Settings.ROOT_BACK_ACTION_WIDE else Settings.ROOT_BACK_ACTION_NARROW
    val action by setting.observeAsState(setting.valueCompat)

    // Сворачиваем сами, а не отдаём «Назад» системе: она сворачивает только задачу, открытую из лаунчера,
    // а окно из «Открыть в новом окне» и ярлыка закрыла бы
    BackHandler(enabled) {
        when (action) {
            RootBackAction.ASK -> stack.reset(ExitPage)
            RootBackAction.MINIMIZE -> activity.moveTaskToBack(true)
            RootBackAction.CLOSE -> activity.finishAndRemoveTask() // и убрать из недавних
        }
    }

    MftlrsPageContainer(
        stack = stack,
        windowInsets = windowInsets,
        imeInset = imeInset,
        dialogWidth = MFTLRS_QUESTION_DIALOG_WIDTH,
    )
}
