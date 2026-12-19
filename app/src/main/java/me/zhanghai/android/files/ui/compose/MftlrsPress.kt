/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

// Отклик на нажатие вместо волны (ripple), как в iOS: у элемента с фоном или в рамке (строка, пункт меню, кнопка с
// заливкой) — ровная подсветка, у элемента без фона (значок, текст) бледнеет содержимое. Появляется сразу, после
// отпускания гаснет; короткий тап виден не меньше PRESS_MIN_MILLIS — в прокручиваемом списке нажатие приходит вместе с
// отпусканием. Наведение мышью и пером — слабая подсветка у обоих. Фокус с клавиатуры: у элемента с фоном — подсветка
// сильнее, у элемента без фона — рамка primary (подложку фокуса не отличить от подложки наведения). Волну M3
// выключает MftlrsTheme

private const val PRESS_MIN_MILLIS = 100L
private const val FADE_OUT_MILLIS = 150
private const val PRESSED_HIGHLIGHT_ALPHA = 0.16f
private const val WORKING_HIGHLIGHT_ALPHA = 0.24f // окно ждёт после нажатия — темнее нажатия
private const val FOCUSED_HIGHLIGHT_ALPHA = 0.12f
private const val HOVERED_HIGHLIGHT_ALPHA = 0.08f
private const val PRESSED_CONTENT_ALPHA = 0.4f
private val FOCUS_RING_WIDTH = 2.dp

// Ровная подсветка по форме shape — для строки, пункта меню, плитки. Её же даёт LocalIndication (MftlrsTheme):
// clickable, toggleable и selectable без своей indication
@Composable
fun mftlrsPressHighlight(shape: Shape = RectangleShape): Indication {
    val color = MaterialTheme.colorScheme.onSurface
    return remember(shape, color) { PressIndication(isFade = false, shape, color, focusColor = color) }
}

// Бледнеет содержимое — для значка и текста без фона; подложка наведения и рамка фокуса — по форме shape: у кнопки-
// значка — shapes.medium (пропорции скругления как у FAB), у крошки — shapes.small. Не круг: в mftlrs всё —
// прямоугольники со скруглением (владелец, 2026-12-12)
@Composable
fun mftlrsPressFade(shape: Shape = MaterialTheme.shapes.medium): Indication {
    val colorScheme = MaterialTheme.colorScheme
    val color = colorScheme.onSurface
    val focusColor = colorScheme.primary
    return remember(shape, color, focusColor) { PressIndication(isFade = true, shape, color, focusColor) }
}

// Фон компонента M3 (кнопка, FAB, сегмент, карточка) с подсветкой нажатия. Не indication поверх: место для касания у
// них выше видимой части (minimumInteractiveComponentSize), и подсветка вышла бы за кнопку. isHeld — выглядит нажатым,
// пока true (окно ждёт, MftlrsButtonWork): нажатие не гаснет, а с heldDepth от 0 до 1 темнеет дальше, до
// WORKING_HIGHLIGHT_ALPHA; отпустило — гаснет, как после тапа
@Composable
fun mftlrsPressedColor(
    color: Color,
    interactionSource: InteractionSource,
    isHeld: Boolean = false,
    heldDepth: Float = 0f,
): Color {
    val highlightColor = MaterialTheme.colorScheme.onSurface
    val state = remember(interactionSource) { PressState() }
    val held = remember { Animatable(if (isHeld) 1f else 0f) }

    LaunchedEffect(state) { state.collect(interactionSource) }
    LaunchedEffect(isHeld) {
        if (isHeld) held.snapTo(1f) else held.animateTo(0f, tween(FADE_OUT_MILLIS))
    }

    val heldAlpha = held.value * lerp(PRESSED_HIGHLIGHT_ALPHA, WORKING_HIGHLIGHT_ALPHA, heldDepth)
    val alpha = maxOf(state.highlightAlpha(isFade = false), heldAlpha)
    return if (alpha > 0f) highlightColor.copy(alpha = alpha).compositeOver(color) else color
}

private data class PressIndication(
    val isFade: Boolean,
    val shape: Shape,
    val color: Color,
    val focusColor: Color, // рамка фокуса — только у isFade
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressNode(interactionSource, isFade, shape, color, focusColor)
}

private class PressNode(
    private val interactionSource: InteractionSource,
    private val isFade: Boolean,
    private val shape: Shape,
    private val color: Color,
    private val focusColor: Color,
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

        // Рамка внутри границ элемента: снаружи её срезал бы clip родителя
        val focused = state.focused.value
        if (isFade && focused > 0f) {
            val width = FOCUS_RING_WIDTH.toPx()
            inset(width / 2) {
                drawOutline(shape.createOutline(size, layoutDirection, this), focusColor, focused, Stroke(width))
            }
        }
    }
}

// Отклик по interactionSource: доли от 0 до 1 — pressed (1 — нажат), hovered (наведение), focused (фокус)
private class PressState {
    val pressed = Animatable(0f)
    val hovered = Animatable(0f)
    val focused = Animatable(0f)

    // Подложка: у isFade — только наведение (нажатие — бледнением, фокус — рамкой)
    fun highlightAlpha(isFade: Boolean): Float {
        val hover = hovered.value * HOVERED_HIGHLIGHT_ALPHA
        if (isFade) return hover
        return maxOf(hover, focused.value * FOCUSED_HIGHLIGHT_ALPHA, pressed.value * PRESSED_HIGHLIGHT_ALPHA)
    }

    suspend fun collect(interactionSource: InteractionSource): Unit = coroutineScope {
        val presses = mutableListOf<PressInteraction.Press>()
        val hovers = mutableListOf<HoverInteraction.Enter>()
        val focuses = mutableListOf<FocusInteraction.Focus>()
        var pressMark = TimeSource.Monotonic.markNow()
        var pressJob: Job? = null
        var hoverJob: Job? = null
        var focusJob: Job? = null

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

        // Появляется сразу, гаснет плавно
        fun show(animatable: Animatable<Float, AnimationVector1D>, isShown: Boolean, job: Job?): Job? {
            val target = if (isShown) 1f else 0f
            if (target == animatable.targetValue) return job
            job?.cancel()
            return launch {
                if (isShown) animatable.snapTo(target) else animatable.animateTo(target, tween(FADE_OUT_MILLIS))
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

            hoverJob = show(hovered, hovers.isNotEmpty(), hoverJob)
            focusJob = show(focused, focuses.isNotEmpty(), focusJob)
        }
    }
}
