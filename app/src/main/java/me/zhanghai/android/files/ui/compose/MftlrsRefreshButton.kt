/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R

// Двойной тап по «Обновить» не должен остановить только что начатую работу
private const val STOP_DELAY_MILLIS = 700L

/**
 * Кнопка-значок «Обновить», которая сама показывает работу (владелец, 2026-12-17): пока [isWorking] — значок плавно
 * разгоняется и крутится, работа кончилась — докручивает до исходного положения (хоть один оборот, [RefreshSpin]).
 * Тап во время работы — [onStop] (не раньше [STOP_DELAY_MILLIS]), название для TalkBack и подсказки — [stopLabel]; в
 * остальное время, и пока значок докручивает, — [onRefresh]. Поворот — слоем при отрисовке, без перекомпоновки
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
    val spin = remember { RefreshSpin() }
    var angle by remember { mutableFloatStateOf(0f) }
    var isStopEnabled by remember { mutableStateOf(false) }
    LaunchedEffect(isWorking) {
        isStopEnabled = false
        if (isWorking) {
            spin.start()
            launch {
                delay(STOP_DELAY_MILLIS)
                isStopEnabled = true
            }
        } else {
            spin.finish()
        }
        while (spin.isSpinning) {
            withFrameNanos { spin.onFrame(it) }
            angle = spin.angle
        }
    }

    MftlrsIconButton(
        onClick = {
            if (!isWorking) {
                onRefresh()
            } else if (isStopEnabled) {
                onStop()
            }
        },
        label = if (isWorking) stopLabel else stringResource(R.string.refresh),
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.refresh_icon_control_normal_24dp),
            contentDescription = null,
            modifier = Modifier.graphicsLayer { rotationZ = angle },
            tint = tint,
        )
    }
}
