/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import me.zhanghai.android.files.ui.compose.PressGuard
import me.zhanghai.android.files.ui.compose.consumeTouches
import me.zhanghai.android.files.ui.compose.guardPresses

internal const val PAGE_DIALOG_SHOW_MILLIS = 250
internal const val PAGE_DIALOG_HIDE_MILLIS = 200
private const val TOUCH_GUARD_MILLIS = 300L // не меньше, даже если анимации в системе выключены
private const val HIDDEN_SCALE = 0.9f

private val MARGIN = 16.dp // от краёв экрана, системных панелей и клавиатуры

// Диалог по центру — окно Dialog во весь экран: размер окна не зависит ни от содержимого, ни от клавиатуры, поэтому
// внутри можно анимировать высоту (gotchas.md, «Окно по центру дрожит с клавиатурой»). Окно над клавиатурой
// (safeDrawing). Затемнение рисует сам: затемнение окна Dialog — свойство окна, по странице его не задать; появление и
// уход — тоже свои, системная анимация окна выключена. «Назад» — onBack (у окна свой диспетчер), тап мимо —
// onDismissRequest. Ширина — по содержимому (PageLayout: по странице, не больше места). visible = false — уходит с
// анимацией. isUnprompted — окно вышло само, без нажатия (вопрос операции, объяснение разрешения): пока появляется и
// уходит, ни кнопки, ни «Назад» не нажимаются. awaitsDrawn — анимация появления ждёт первых кадров окна
@Composable
internal fun PageDialog(
    visible: Boolean,
    isUnprompted: Boolean,
    awaitsDrawn: Boolean,
    scrimAlpha: Float,
    pressGuard: PressGuard,
    onDismissRequest: () -> Unit,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var isShown by remember { mutableStateOf(false) }
    var isSettled by remember { mutableStateOf(false) } // показано целиком
    val canPress = visible && (isSettled || !isUnprompted)
    val currentCanPress by rememberUpdatedState(canPress)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    LaunchedEffect(visible) {
        isSettled = false
        if (visible) {
            isShown = true
            if (awaitsDrawn) awaitPageDialogDrawn()
            val startMillis = SystemClock.uptimeMillis()
            progress.animateTo(1f, tween(PAGE_DIALOG_SHOW_MILLIS, easing = FastOutSlowInEasing))
            delay(startMillis + TOUCH_GUARD_MILLIS - SystemClock.uptimeMillis())
            isSettled = true
        } else if (isShown) {
            progress.animateTo(0f, tween(PAGE_DIALOG_HIDE_MILLIS, easing = FastOutSlowInEasing))
            isShown = false
        }
    }

    if (!isShown) return

    Dialog(
        onDismissRequest = { if (currentCanPress) onBack() }, // уходящий диалог «Назад» не ловит
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DialogWindowEffect()
        val scrimColor = MaterialTheme.colorScheme.scrim

        // Окно растянуто на весь экран. Тап мимо Surface — затемнению за ней: соседи по касанию не делятся, а Surface
        // касания забирает
        Box(
            modifier = Modifier
                .fillMaxSize()
                .guardPresses(pressGuard),
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(scrimColor, alpha = scrimAlpha * progress.value) }
                    .pointerInput(Unit) { detectTapGestures { if (currentCanPress) currentOnDismissRequest() } },
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(MARGIN),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = progress.value
                            val scale = lerp(HIDDEN_SCALE, 1f, progress.value)
                            scaleX = scale
                            scaleY = scale
                        }
                        .then(if (isUnprompted && !canPress) Modifier.consumeTouches() else Modifier),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainer, // как у панели снизу
                    content = content,
                )
            }
        }
    }
}

// Композиция окна и первая отрисовка — долгие кадры: анимация, начатая до них, дошла бы до конца за один кадр. В первом
// кадре — композиция, во втором рисуется само окно Dialog, третий — уже после
internal suspend fun awaitPageDialogDrawn() {
    repeat(3) { withFrameNanos {} }
}

// Затемнение и анимация окна — свои
@Composable
private fun DialogWindowEffect() {
    val window = (LocalView.current.parent as DialogWindowProvider).window

    SideEffect {
        window.setWindowAnimations(0)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }
}
