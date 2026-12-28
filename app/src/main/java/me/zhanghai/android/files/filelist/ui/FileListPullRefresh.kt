/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

private val GAP_HEIGHT = PullToRefreshDefaults.PositionalThreshold // порог жеста и зазор над списком при обновлении
private val INDICATOR_SIZE = 28.dp // крупнее кружка PullToRefreshBox (крутилка 16 dp): стоит на пустом месте
private val INDICATOR_STROKE = 3.dp
private const val FADE_MILLIS = 150
private const val ARROW_MAX_SWEEP = 300f
private const val ARROW_HEAD = 1.6f // половина ширины наконечника — в толщинах линии

// Ушёл ниже — следующий переход порога снова с вибрацией: как гистерезис свайпа между папками (24 dp из 80)
private const val VIBRATION_REARM_FRACTION = 0.7f

// Кто показывает обновление: жест — значок в зазоре над списком (HANDOFF — «Обновить» на панели: стрелка растворяется,
// работу показывает крутящаяся кнопка); кнопка, клавиатура, перечитывание — кружок поверх
private enum class PullMode { IDLE, GESTURE, HANDOFF, OVERLAY }

/**
 * «Потянуть вниз» (decisions.md): список уезжает за пальцем, в зазоре над ним — стрелка; отпустил за порогом —
 * вибрация уже была на пороге, в зазоре крутилка; обновление кончилось — крутилка растворяется, потом список
 * поднимается. Обновление кнопкой, с клавиатуры и само (перечитывание) — кружок поверх списка, как у PullToRefreshBox.
 * isRefreshOnButton («Обновить» на панели: поиск, режим выбора, выбор для другого приложения; ↻ на отметке «Список не
 * обновлён»): жест тот же, но после отпускания не ждёт — стрелка растворяется, список поднимается, работу показывает
 * крутящееся «Обновить»
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileListPullRefresh(
    isRefreshing: Boolean,
    isRefreshOnButton: Boolean,
    onRefresh: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    var mode by remember { mutableStateOf(PullMode.IDLE) }
    val fadeAlpha = remember { Animatable(1f) }
    var isFading by remember { mutableStateOf(false) } // значок растворяется — список ещё внизу
    val currentIsRefreshing by rememberUpdatedState(isRefreshing)

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            if (mode == PullMode.IDLE) mode = PullMode.OVERLAY
            fadeAlpha.snapTo(1f)
        } else if (mode == PullMode.GESTURE) {
            isFading = true
            fadeAlpha.animateTo(0f, tween(FADE_MILLIS))
            isFading = false // pullToRefresh прячет, как только isRefreshing = false: список поднимается
        }
    }
    LaunchedEffect(mode) {
        if (mode != PullMode.HANDOFF) return@LaunchedEffect
        fadeAlpha.snapTo(1f)
        fadeAlpha.animateTo(0f, tween(FADE_MILLIS))
        isFading = false
    }
    // Значок ушёл совсем — кто покажет следующее обновление, решит оно само
    LaunchedEffect(state) {
        snapshotFlow { state.distanceFraction == 0f && !currentIsRefreshing && !isFading }
            .collect { if (it) mode = PullMode.IDLE }
    }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state) {
        var isArmed = true
        snapshotFlow { state.distanceFraction }.collect { fraction ->
            if (mode != PullMode.IDLE || currentIsRefreshing) return@collect
            if (isArmed && fraction >= 1f) {
                isArmed = false
                haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            } else if (fraction < VIBRATION_REARM_FRACTION) {
                isArmed = true
            }
        }
    }

    val gapPx = with(LocalDensity.current) { GAP_HEIGHT.toPx() }
    val isGap = mode != PullMode.OVERLAY
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = isRefreshing || isFading,
                state = state,
                threshold = GAP_HEIGHT,
                onRefresh = {
                    if (isRefreshOnButton) {
                        mode = PullMode.HANDOFF
                        isFading = true // сразу: список встаёт на порог, а не начинает подниматься
                    } else {
                        mode = PullMode.GESTURE
                    }
                    onRefresh()
                },
            ),
    ) {
        // Сдвиг — слоем, при отрисовке: строки за пальцем не пересобираются и не перемеряются
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = if (isGap) state.distanceFraction * gapPx else 0f },
            content = content,
        )
        if (isGap) {
            val isShown by remember { derivedStateOf { state.distanceFraction > 0f || mode != PullMode.IDLE } }
            if (isShown) GapIndicator(state, mode, { fadeAlpha.value }, gapPx)
        } else {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

// Посередине зазора (пока он меньше значка — у верха): стрелка проявляется и дорисовывается с ходом пальца, после
// отпускания — крутилка (в поиске — стрелка целиком), потом растворяется
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.GapIndicator(
    state: PullToRefreshState,
    mode: PullMode,
    fadeAlpha: () -> Float,
    gapPx: Float,
) {
    val color = MaterialTheme.colorScheme.primary
    val isReleased = mode == PullMode.GESTURE || mode == PullMode.HANDOFF
    val modifier = Modifier
        .align(Alignment.TopCenter)
        .size(INDICATOR_SIZE)
        .graphicsLayer {
            translationY = ((state.distanceFraction * gapPx - size.height) / 2).coerceAtLeast(0f)
            alpha = if (isReleased) fadeAlpha() else state.distanceFraction.coerceIn(0f, 1f)
        }
    if (mode == PullMode.GESTURE) {
        CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = INDICATOR_STROKE)
    } else {
        Canvas(modifier) {
            val progress = if (isReleased) 1f else state.distanceFraction.coerceIn(0f, 1f)
            drawPullArrow(progress, color, INDICATOR_STROKE.toPx())
        }
    }
}

// Дуга растёт и поворачивается с ходом пальца, на конце — наконечник по касательной. Радиус — как у крутилки: после
// отпускания стрелка сменяется крутилкой на том же месте
private fun DrawScope.drawPullArrow(progress: Float, color: Color, strokePx: Float) {
    val radius = (size.minDimension - strokePx) / 2
    val start = -90f + 180f * progress
    val sweep = ARROW_MAX_SWEEP * progress
    drawArc(
        color = color,
        startAngle = start,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2, radius * 2),
        style = Stroke(width = strokePx, cap = StrokeCap.Round),
    )
    val end = Math.toRadians((start + sweep).toDouble())
    val normal = Offset(cos(end).toFloat(), sin(end).toFloat())
    val tangent = Offset(-normal.y, normal.x) // по ходу дуги
    val point = center + normal * radius
    val head = strokePx * ARROW_HEAD * progress
    val tip = point + tangent * head
    val outer = point + normal * head
    val inner = point - normal * head
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(outer.x, outer.y)
        lineTo(inner.x, inner.y)
        close()
    }
    drawPath(path, color)
}
