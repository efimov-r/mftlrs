/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R

/**
 * Кнопка-значок «Обновить», которая сама показывает работу ([MftlrsRefreshWork]): пока [isWorking] — значок крутится,
 * тап — [onStop], название для TalkBack и подсказки — [stopLabel]; в остальное время, и пока значок докручивает, —
 * [onRefresh]
 */
@Composable
fun MftlrsRefreshButton(
    isWorking: Boolean,
    onRefresh: () -> Unit,
    onStop: () -> Unit,
    stopLabel: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val work = rememberMftlrsRefreshWork(isWorking)

    MftlrsIconButton(
        onClick = { work.click(onRefresh, onStop) },
        label = if (isWorking) stopLabel else stringResource(R.string.refresh),
        modifier = modifier,
    ) {
        MftlrsRefreshIcon(work, tint = tint)
    }
}
