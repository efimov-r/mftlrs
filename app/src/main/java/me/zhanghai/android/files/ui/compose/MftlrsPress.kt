/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

// Отклик на нажатие вместо волны (ripple), как в iOS: у элемента с фоном или в рамке (строка, пункт меню, кнопка с
// заливкой) — ровная подсветка, у элемента без фона (значок, текст) бледнеет содержимое. Появляется сразу, после
// отпускания гаснет; короткий тап виден не меньше PRESS_MIN_MILLIS — в прокручиваемом списке нажатие приходит вместе с
// отпусканием. Наведение мышью и фокус с клавиатуры — слабая подсветка у обоих. Волну M3 выключает MftlrsTheme

private const val PRESS_MIN_MILLIS = 100L
private const val FADE_OUT_MILLIS = 150
private const val PRESSED_HIGHLIGHT_ALPHA = 0.16f
private const val FOCUSED_HIGHLIGHT_ALPHA = 0.12f
private const val HOVERED_HIGHLIGHT_ALPHA = 0.08f
private const val PRESSED_CONTENT_ALPHA = 0.4f

// Ровная подсветка по форме shape — для строки, пункта меню, плитки. Её же даёт LocalIndication (MftlrsTheme):
// clickable, toggleable и selectable без своей indication
@Composable
fun mftlrsPressHighlight(shape: Shape = RectangleShape): Indication {
    val color = MaterialTheme.colorScheme.onSurface
    return remember(shape, color) { PressIndication(isFade = false, shape, color) }
}

// Бледнеет содержимое — для значка и текста без фона; наведение и фокус — подсветка по форме shape
@Composable
fun mftlrsPressFade(shape: Shape = CircleShape): Indication {
    val color = MaterialTheme.colorScheme.onSurface
    return remember(shape, color) { PressIndication(isFade = true, shape, color) }
}

// Фон компонента M3 (кнопка, FAB, сегмент, карточка) с подсветкой нажатия. Не indication поверх: место для касания у
// них выше видимой части (minimumInteractiveComponentSize), и подсветка вышла бы за кнопку
@Composable
fun mftlrsPressedColor(color: Color, interactionSource: InteractionSource): Color {
    val highlightColor = MaterialTheme.colorScheme.onSurface
    val state = remember(interactionSource) { PressState() }

    LaunchedEffect(state) { state.collect(interactionSource) }

    val alpha = state.highlightAlpha(isFade = false)
    return if (alpha > 0f) highlightColor.copy(alpha = alpha).compositeOver(color) else color
}

private data class PressIndication(
    val isFade: Boolean,
    val shape: Shape,
    val color: Color,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressNode(interactionSource, isFade, shape, color)
}

private class PressNode(
    private val interactionSource: InteractionSource,
    private val isFade: Boolean,
    private val shape: Shape,
    private val color: Color,
) : Modifier.Node(), DrawModifierNode {
    private val state = PressState()
    private val layerPaint = Paint()

    override fun onAttach() {
        coroutineScope.launch { state.collect(interactionSource) }
    }

    override fun ContentDrawScope.draw() {
        val pressed = state.pressed.value
        if (isFade && pressed > 0f) {
            layerPaint.alpha = lerp(1f, PRESSED_CONTENT_ALPHA, pressed)
            drawContext.canvas.saveLayer(size.toRect(), layerPaint)
            drawContent()
            drawContext.canvas.restore()
        } else {
            drawContent()
        }

        val alpha = state.highlightAlpha(isFade)
        if (alpha > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha)
    }
}

// Отклик по interactionSource: pressed — доля нажатия (1 — нажат), highlight — подсветка наведения и фокуса
private class PressState {
    val pressed = Animatable(0f)
    val highlight = Animatable(0f)

    fun highlightAlpha(isFade: Boolean): Float =
        maxOf(highlight.value, if (isFade) 0f else pressed.value * PRESSED_HIGHLIGHT_ALPHA)

    suspend fun collect(interactionSource: InteractionSource): Unit = coroutineScope {
        val presses = mutableListOf<PressInteraction.Press>()
        val hovers = mutableListOf<HoverInteraction.Enter>()
        val focuses = mutableListOf<FocusInteraction.Focus>()
        var pressMark = TimeSource.Monotonic.markNow()
        var pressJob: Job? = null
        var highlightJob: Job? = null

        // Отпустили — гаснет, но тап держится PRESS_MIN_MILLIS; отмена (началась прокрутка) — гаснет сразу
        fun release(press: PressInteraction.Press, isTap: Boolean) {
            presses -= press
            if (presses.isNotEmpty()) return
            val wait = if (isTap) PRESS_MIN_MILLIS - pressMark.elapsedNow().inWholeMilliseconds else 0L
            pressJob?.cancel()
            pressJob = launch {
                delay(wait)
                pressed.animateTo(0f, tween(FADE_OUT_MILLIS))
            }
        }

        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    presses += interaction
                    pressMark = TimeSource.Monotonic.markNow()
                    pressJob?.cancel()
                    pressJob = launch { pressed.snapTo(1f) }
                }
                is PressInteraction.Release -> release(interaction.press, isTap = true)
                is PressInteraction.Cancel -> release(interaction.press, isTap = false)
                is HoverInteraction.Enter -> hovers += interaction
                is HoverInteraction.Exit -> hovers -= interaction.enter
                is FocusInteraction.Focus -> focuses += interaction
                is FocusInteraction.Unfocus -> focuses -= interaction.focus
            }

            val target = when {
                focuses.isNotEmpty() -> FOCUSED_HIGHLIGHT_ALPHA
                hovers.isNotEmpty() -> HOVERED_HIGHLIGHT_ALPHA
                else -> 0f
            }
            if (target != highlight.targetValue) {
                highlightJob?.cancel()
                highlightJob = launch {
                    if (target > highlight.value) highlight.snapTo(target) else highlight.animateTo(target, tween(FADE_OUT_MILLIS))
                }
            }
        }
    }
}
