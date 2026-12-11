/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import android.os.SystemClock
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val HOVER_DELAY_MILLIS = 500L
private const val HOVER_WARM_MILLIS = 500L // после ухода подсказки соседняя показывается сразу
private const val LONG_PRESS_MIN_SHOWN_MILLIS = 1500L // как у TooltipBox: отпустил сразу — подсказку успеть прочитать
private val TOOLTIP_SPACING = 4.dp // от кнопки, как у TooltipBox

// Подсказка у кнопки без подписи — её название (владелец, 2026-12-11). Палец и перо на экране — долгое нажатие, с
// вибрацией; отпускание после него кнопку не нажимает. Мышь и перо над экраном — наведение: TooltipBox наведение
// пера не замечает, а у мыши показывает сразу, и подсказки мелькают, когда ведёшь по ряду значков; здесь — через
// 0,5 с, а пока видна другая подсказка или она ушла меньше 0,5 с назад — сразу. После нажатия наведением не
// показывается, пока указатель не уйдёт с кнопки. С клавиатуры — при фокусе
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MftlrsTooltip(
    label: String,
    content: @Composable () -> Unit,
) {
    val state = rememberTooltipState(isPersistent = true)
    val haptic = LocalHapticFeedback.current
    val inputModeManager = LocalInputModeManager.current
    val scope = rememberCoroutineScope()
    val focusJob = remember { arrayOf<Job?>(null) }
    val density = LocalDensity.current
    val topInsets = WindowInsets.safeDrawing
    val positionProvider = remember(density, topInsets) {
        TooltipPositionProvider(with(density) { TOOLTIP_SPACING.roundToPx() }) { topInsets.getTop(density) }
    }

    TooltipBox(
        positionProvider = positionProvider,
        tooltip = { PlainTooltip { Text(label) } },
        state = state,
        modifier = Modifier
            .tooltipOnLongPress(state, haptic)
            .tooltipOnHover(state)
            .onFocusChanged { focus ->
                focusJob[0]?.cancel()
                focusJob[0] = if (focus.isFocused && inputModeManager.inputMode == InputMode.Keyboard) {
                    scope.launch { state.show(MutatePriority.UserInput) }
                } else {
                    null
                }
            },
        enableUserInput = false,
        content = content,
    )
}

// Над кнопкой по центру, у края окна — прижата к нему. Над кнопкой не помещается ниже строки состояния и выреза — под
// кнопкой: окно подсказки система туда не пускает, а сдвигает вниз, на саму кнопку (у верхней панели);
// TooltipAnchorPosition.Above проверяет только край окна. topInset читается при расчёте: инсеты в композиции
// перерисовывали бы каждую кнопку, пока едет клавиатура
private class TooltipPositionProvider(
    private val spacing: Int,
    private val topInset: () -> Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2)
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top - spacing - popupContentSize.height
        val y = if (above >= topInset()) above else anchorBounds.bottom + spacing
        return IntOffset(x, y)
    }
}

// Как в TooltipBox: видна, пока палец держат, и не меньше LONG_PRESS_MIN_SHOWN_MILLIS
@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.tooltipOnLongPress(state: TooltipState, haptic: HapticFeedback): Modifier =
    pointerInput(state, haptic) {
        coroutineScope {
            var hideJob: Job? = null
            awaitEachGesture {
                val pass = PointerEventPass.Initial
                val down = awaitFirstDown(pass = pass)
                if (down.type != PointerType.Touch && down.type != PointerType.Stylus) return@awaitEachGesture
                try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(pass) }
                    return@awaitEachGesture // отпустили или увели палец раньше
                } catch (_: PointerEventTimeoutCancellationException) {
                }

                hideJob?.cancel()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val shownAt = SystemClock.uptimeMillis()
                launch { state.show(MutatePriority.PreventUserInput) }
                waitForUpOrCancellation(pass)?.consume()
                hideJob = launch {
                    delay(LONG_PRESS_MIN_SHOWN_MILLIS - (SystemClock.uptimeMillis() - shownAt))
                    state.dismiss()
                }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.tooltipOnHover(state: TooltipState): Modifier =
    pointerInput(state) {
        coroutineScope {
            var showJob: Job? = null
            var isPressed = false
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val type = event.changes.firstOrNull()?.type
                    if (type != PointerType.Mouse && type != PointerType.Stylus) continue
                    when (event.type) {
                        PointerEventType.Enter -> if (!isPressed) {
                            val isWarm = HoverTooltip.isWarm()
                            showJob?.cancel()
                            showJob = launch { showOnHover(state, isWarm) }
                        }
                        PointerEventType.Exit -> {
                            isPressed = false
                            showJob?.cancel()
                        }
                        PointerEventType.Press -> {
                            isPressed = true
                            showJob?.cancel()
                        }
                    }
                }
            }
        }
    }

// Отмена — подсказка уходит: TooltipState с приоритетом UserInput скрывается сам
@OptIn(ExperimentalMaterial3Api::class)
private suspend fun showOnHover(state: TooltipState, isWarm: Boolean) {
    if (!isWarm) delay(HOVER_DELAY_MILLIS)
    HoverTooltip.shown = state
    try {
        state.show(MutatePriority.UserInput)
    } finally {
        if (HoverTooltip.shown === state) {
            HoverTooltip.shown = null
            HoverTooltip.hiddenAtMillis = SystemClock.uptimeMillis()
        }
    }
}

// Подсказка, показанная наведением; одна на всё приложение (TooltipBox показывает не больше одной). Только главный поток
@OptIn(ExperimentalMaterial3Api::class)
private object HoverTooltip {
    var shown: TooltipState? = null
    var hiddenAtMillis = 0L

    fun isWarm(): Boolean = shown != null || SystemClock.uptimeMillis() - hiddenAtMillis < HOVER_WARM_MILLIS
}
