/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

private const val SHOW_DURATION_MILLIS = 250
private const val HIDE_DURATION_MILLIS = 200
private const val HIDDEN_SCALE = 0.9f

private val MARGIN = 16.dp // от краёв экрана, системных панелей и клавиатуры

// Диалог по центру — окно Dialog во весь экран: размер окна не зависит ни от содержимого, ни от клавиатуры, поэтому
// внутри можно анимировать высоту (gotchas.md, «Окно по центру дрожит с клавиатурой»). Окно над клавиатурой
// (safeDrawing). Затемнение рисует сам: затемнение окна Dialog — свойство окна, по странице его не задать; появление и
// уход — тоже свои, системная анимация окна выключена. «Назад» — onBack (у окна свой диспетчер), тап мимо —
// onDismissRequest. visible = false — уходит с анимацией
@Composable
internal fun PageDialog(
    visible: Boolean,
    width: Dp,
    scrimAlpha: Float,
    onDismissRequest: () -> Unit,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var isShown by remember { mutableStateOf(false) }
    val currentVisible by rememberUpdatedState(visible)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    LaunchedEffect(visible) {
        if (visible) {
            isShown = true
            progress.animateTo(1f, tween(SHOW_DURATION_MILLIS, easing = FastOutSlowInEasing))
        } else if (isShown) {
            progress.animateTo(0f, tween(HIDE_DURATION_MILLIS, easing = FastOutSlowInEasing))
            isShown = false
        }
    }

    if (!isShown) return

    Dialog(
        onDismissRequest = { if (currentVisible) onBack() }, // уходящий диалог «Назад» не ловит
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DialogWindowEffect()
        val scrimColor = MaterialTheme.colorScheme.scrim

        // Окно растянуто на весь экран. Тап мимо Surface — затемнению за ней: соседи по касанию не делятся, а Surface
        // касания забирает
        Box(modifier = Modifier.fillMaxSize()) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(scrimColor, alpha = scrimAlpha * progress.value) }
                    .pointerInput(Unit) { detectTapGestures { if (currentVisible) currentOnDismissRequest() } },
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
                        .widthIn(max = width)
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = progress.value
                            val scale = lerp(HIDDEN_SCALE, 1f, progress.value)
                            scaleX = scale
                            scaleY = scale
                        },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainer, // как у панели снизу
                    content = content,
                )
            }
        }
    }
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
