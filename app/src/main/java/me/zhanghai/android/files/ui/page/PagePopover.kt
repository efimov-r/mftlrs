/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.core.graphics.Insets
import me.zhanghai.android.files.ui.compose.PressGuard
import me.zhanghai.android.files.ui.compose.guardPresses
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_FLOATING
import me.zhanghai.android.files.ui.theme.MFTLRS_POPUP_MARGIN
import kotlin.math.roundToInt

private const val SHOW_DURATION_MILLIS = 120
private const val HIDE_DURATION_MILLIS = 75
private const val HIDDEN_SCALE = 0.8f
private const val Z_INDEX = 1f


// Окно у кнопки (anchor) — слой в окне экрана, как PageSheet, а не своё окно (Popup, Dialog): координаты кнопки —
// те же, «Назад» — BackHandler, клавиатура и смена высоты — как у панели. Под кнопкой, правым краем к ней, не выходит за
// окно; растёт вниз. Без затемнения, с тенью; тап мимо — onDismissRequest (касание экрану не уходит), «Назад» и Esc —
// onBack. Появление и уход — масштаб из угла у кнопки. Ширина — по содержимому (PageLayout: по странице, не больше
// места). visible = false — уходит с анимацией
@Composable
internal fun PagePopover(
    visible: Boolean,
    anchor: MftlrsPageAnchor,
    windowInsets: Insets, // px: системные панели и клавиатура
    pressGuard: PressGuard,
    onDismissRequest: () -> Unit,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var isShown by remember { mutableStateOf(false) }
    val currentVisible by rememberUpdatedState(visible)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val currentOnBack by rememberUpdatedState(onBack)
    val focusRequester = remember { FocusRequester() }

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

    // Появляется в композиции позже остальных — срабатывает первым
    BackHandler(enabled = visible) { currentOnBack() }
    // Фокус — в окне: Esc и Tab с клавиатуры начинают с него
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(Z_INDEX)
            .guardPresses(pressGuard),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { if (currentVisible) currentOnDismissRequest() } },
        )
        PopoverLayout(anchor = anchor, windowInsets = windowInsets) {
            Surface(
                modifier = Modifier
                    .graphicsLayer {
                        alpha = progress.value
                        val scale = lerp(HIDDEN_SCALE, 1f, progress.value)
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(1f, 0f) // угол у кнопки
                    }
                    .onPreviewKeyEvent {
                        val isEscape = it.key == Key.Escape && it.type == KeyEventType.KeyDown
                        if (isEscape && currentVisible) currentOnBack()
                        isEscape
                    }
                    .focusRequester(focusRequester)
                    .focusable(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer, // как у панели снизу
                shadowElevation = MFTLRS_ELEVATION_FLOATING,
                content = content,
            )
        }
    }
}

// Под кнопкой, правым краем к ней; не выходит за окно без системных панелей и клавиатуры: не влезает вниз — выше, по
// высоте — не больше места (страница прокручивается). Кнопки нет — в правом верхнем углу
@Composable
private fun PopoverLayout(
    anchor: MftlrsPageAnchor,
    windowInsets: Insets,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val margin = MFTLRS_POPUP_MARGIN.roundToPx()
        val left = windowInsets.left + margin
        val top = windowInsets.top + margin
        val right = constraints.maxWidth - windowInsets.right - margin
        val bottom = constraints.maxHeight - windowInsets.bottom - margin
        val placeable = measurables.single().measure(
            Constraints(
                maxWidth = (right - left).coerceAtLeast(0),
                maxHeight = (bottom - top).coerceAtLeast(0),
            ),
        )

        layout(constraints.maxWidth, constraints.maxHeight) {
            // Слой — не обязательно в начале окна: место кнопки — в свои координаты
            val bounds = anchor.bounds
            val local = bounds?.let { coordinates?.windowToLocal(Offset(it.right, it.bottom)) ?: it.bottomRight }
            val anchorRight = local?.x?.roundToInt() ?: right
            val anchorBottom = local?.y?.roundToInt() ?: top
            val x = (anchorRight - placeable.width).coerceAtMost(right - placeable.width).coerceAtLeast(left)
            val y = anchorBottom.coerceAtMost(bottom - placeable.height).coerceAtLeast(top)
            placeable.place(x, y)
        }
    }
}
