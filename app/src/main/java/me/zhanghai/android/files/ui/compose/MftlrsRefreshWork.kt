/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R

// Двойной тап по «Обновить» не должен остановить только что начатую работу
private const val STOP_DELAY_MILLIS = 700L

/**
 * «Обновить», который сам показывает работу (владелец, 2026-12-17), — общее у кнопки-значка ([MftlrsRefreshButton]) и
 * строки со значком (поиск SMB). Пока работа идёт — значок ([MftlrsRefreshIcon]) плавно разгоняется и крутится,
 * кончилась — докручивает до исходного положения (хоть один оборот, [RefreshSpin]). [click] во время работы — стоп (не
 * раньше [STOP_DELAY_MILLIS]), в остальное время, и пока значок докручивает, — обновить
 */
@Stable
class MftlrsRefreshWork internal constructor() {
    internal val spin = RefreshSpin()
    internal var angle by mutableFloatStateOf(0f) // читать в слое — без перекомпоновки на каждом кадре
    internal var isWorking = false // с последней композиции
    internal var isStopEnabled = false

    fun click(onRefresh: () -> Unit, onStop: () -> Unit) {
        if (!isWorking) {
            onRefresh()
        } else if (isStopEnabled) {
            onStop()
        }
    }
}

@Composable
fun rememberMftlrsRefreshWork(isWorking: Boolean): MftlrsRefreshWork {
    val work = remember { MftlrsRefreshWork() }
    work.isWorking = isWorking

    LaunchedEffect(isWorking) {
        work.isStopEnabled = false
        if (isWorking) {
            work.spin.start()
            launch {
                delay(STOP_DELAY_MILLIS)
                work.isStopEnabled = true
            }
        } else {
            work.spin.finish()
        }
        while (work.spin.isSpinning) {
            withFrameNanos { work.spin.onFrame(it) }
            work.angle = work.spin.angle
        }
    }
    return work
}

// Значок «Обновить», который крутится по [work]; поворот — слоем при отрисовке, без перекомпоновки
@Composable
fun MftlrsRefreshIcon(work: MftlrsRefreshWork, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(
        painter = painterResource(R.drawable.refresh_icon_control_normal_24dp),
        contentDescription = null,
        modifier = modifier.graphicsLayer { rotationZ = work.angle },
        tint = tint,
    )
}
