/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import kotlin.math.roundToInt

private val THUMB_WIDTH = 4.dp
private val THUMB_DRAGGED_WIDTH = 8.dp
private val THUMB_HEIGHT = 52.dp
private val THUMB_EDGE_PADDING = 2.dp // от края экрана: у скруглённых углов дисплея тонкую ручку срезало бы
private val TOUCH_WIDTH = 48.dp // ручку берут в полосе у края такой ширины
private val TOUCH_EXTRA_HEIGHT = 8.dp // и чуть выше и ниже ручки
private const val TRACK_ALPHA = 0.2f
private const val HIDE_DELAY_MILLIS = 1500L
private const val SHOW_MILLIS = 150
private const val HIDE_MILLIS = 300
private const val MIN_SCREENS_TO_DRAG = 3 // короче — только индикатор, ручку не взять

/**
 * Обёртка над [content] (ленивой сеткой на [state]) с полосой быстрой прокрутки справа. Видна при прокрутке, пока её
 * тянут и пока мышь или перо у правого края; гаснет через [HIDE_DELAY_MILLIS] после остановки. В покое — тонкая
 * неяркая ручка без дорожки; взятая — шире, цвета primary, с дорожкой. Берут только саму ручку, пока она видна и
 * список не короче [MIN_SCREENS_TO_DRAG] экранов: свайп у края — обычная прокрутка (владелец, 2026-12-12).
 * Считает, что у всех строк одна высота. [bottomPadding] — отступ полосы снизу (системная панель). [isSuppressed] —
 * список уезжает с экрана (сдвиг папок): полоса гаснет сразу, без затухания, иначе пролетела бы через экран вместе с
 * ним, и после не возвращается до новой прокрутки.
 */
@Composable
fun MftlrsFastScrollbar(
    state: LazyGridState,
    columnCount: Int,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    isSuppressed: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val colorScheme = MaterialTheme.colorScheme
    val maxScroll by remember(state, columnCount) { derivedStateOf { state.maxScroll(columnCount) } }
    val progress by remember(state, columnCount) {
        derivedStateOf {
            val max = maxScroll
            if (max > 0) (state.scroll(columnCount).toFloat() / max).coerceIn(0f, 1f) else 0f
        }
    }
    val isDraggable by remember(state, columnCount) {
        derivedStateOf {
            maxScroll > 0 && maxScroll >= (MIN_SCREENS_TO_DRAG - 1) * state.layoutInfo.viewportSize.height
        }
    }
    var isDragging by remember { mutableStateOf(false) }
    var isEdgeHovered by remember { mutableStateOf(false) }
    var isShown by remember { mutableStateOf(false) }
    val isScrolling = state.isScrollInProgress

    LaunchedEffect(isScrolling, isDragging, isEdgeHovered, isSuppressed) {
        if (isSuppressed) {
            isShown = false
        } else if (isScrolling || isDragging || isEdgeHovered) {
            isShown = true
        } else {
            delay(HIDE_DELAY_MILLIS)
            isShown = false
        }
    }

    val animatedAlpha = remember { Animatable(0f) }
    LaunchedEffect(isShown, isSuppressed) {
        if (isSuppressed) {
            animatedAlpha.snapTo(0f)
        } else {
            animatedAlpha.animateTo(if (isShown) 1f else 0f, tween(if (isShown) SHOW_MILLIS else HIDE_MILLIS))
        }
    }
    // Гаснет в том же кадре, где список поехал: эффект выше сработал бы кадром позже
    val alpha = if (isSuppressed) 0f else animatedAlpha.value
    val isSuppressedNow by rememberUpdatedState(isSuppressed) // для касаний: обработчик не перезапускается
    val thumbWidth by animateDpAsState(if (isDragging) THUMB_DRAGGED_WIDTH else THUMB_WIDTH, tween(SHOW_MILLIS))
    val thumbColor by animateColorAsState(
        if (isDragging) colorScheme.primary else colorScheme.onSurfaceVariant, tween(SHOW_MILLIS),
    )
    val trackAlpha by animateFloatAsState(if (isDragging) TRACK_ALPHA else 0f, tween(SHOW_MILLIS))

    Box(
        modifier = modifier
            .pointerInput(state, columnCount, bottomPadding, layoutDirection) {
                // Initial: касание видно раньше списка; забираем только касание ручки, остальное — списку
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val isAtEdge = isAtEdge(down.position.x, size.width, TOUCH_WIDTH.toPx(), layoutDirection)
                    if (!isShown || isSuppressedNow || !isDraggable || !isAtEdge) return@awaitEachGesture

                    val thumbHeight = THUMB_HEIGHT.toPx()
                    val trackLength = size.height - bottomPadding.toPx() - thumbHeight
                    val thumbTop = progress * trackLength
                    val extra = TOUCH_EXTRA_HEIGHT.toPx()
                    if (down.position.y !in thumbTop - extra..thumbTop + thumbHeight + extra) return@awaitEachGesture

                    val grabOffset = (down.position.y - thumbTop).coerceIn(0f, thumbHeight) // за что держим ручку
                    down.consume()
                    isDragging = true
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                .firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break

                            change.consume()
                            val fraction = ((change.position.y - grabOffset) / trackLength).coerceIn(0f, 1f)
                            scope.launch { state.scrollToFraction(fraction, columnCount) }
                        }
                    } finally {
                        isDragging = false
                    }
                }
            }
            .pointerInput(layoutDirection) {
                // Мышь и перо над экраном у правого края показывают полосу: ручку видно до нажатия
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull() ?: continue
                        val isHoverPointer = change.type == PointerType.Mouse || change.type == PointerType.Stylus
                        isEdgeHovered = event.type != PointerEventType.Exit && isHoverPointer &&
                            isAtEdge(change.position.x, size.width, TOUCH_WIDTH.toPx(), layoutDirection)
                    }
                }
            },
    ) {
        content()

        if (maxScroll > 0 && alpha > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = THUMB_EDGE_PADDING, bottom = bottomPadding)
                    .fillMaxHeight()
                    .width(THUMB_DRAGGED_WIDTH)
                    .graphicsLayer { this.alpha = alpha },
            ) {
                if (trackAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .fillMaxHeight()
                            .width(thumbWidth)
                            .background(colorScheme.onSurfaceVariant.copy(alpha = trackAlpha), CircleShape),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .layout { measurable, constraints -> // ручка ходит по высоте полосы
                            val thumb = measurable.measure(
                                Constraints.fixed(thumbWidth.roundToPx(), THUMB_HEIGHT.roundToPx())
                            )
                            layout(thumb.width, constraints.maxHeight) {
                                thumb.place(0, (progress * (constraints.maxHeight - thumb.height)).roundToInt())
                            }
                        }
                        .background(thumbColor, CircleShape),
                )
            }
        }
    }
}

// Полоса у конца строки: справа, а при письме справа налево — слева
private fun isAtEdge(x: Float, width: Int, touchWidth: Float, layoutDirection: LayoutDirection): Boolean =
    if (layoutDirection == LayoutDirection.Ltr) x >= width - touchWidth else x <= touchWidth

// Прокрутка в пикселях по номеру строки и смещению
private fun LazyGridState.scroll(columnCount: Int): Int =
    firstVisibleItemIndex / columnCount * rowHeight() + firstVisibleItemScrollOffset

private fun LazyGridState.maxScroll(columnCount: Int): Int {
    val rowHeight = rowHeight()
    val itemCount = layoutInfo.totalItemsCount
    if (rowHeight == 0 || itemCount == 0) return 0
    val rowCount = (itemCount - 1) / columnCount + 1
    return layoutInfo.beforeContentPadding + rowCount * rowHeight + layoutInfo.afterContentPadding -
        layoutInfo.viewportSize.height
}

private suspend fun LazyGridState.scrollToFraction(fraction: Float, columnCount: Int) {
    val rowHeight = rowHeight()
    if (rowHeight == 0) return
    val target = (fraction * maxScroll(columnCount)).roundToInt()
    val row = target / rowHeight
    scrollToItem(index = row * columnCount, scrollOffset = target - row * rowHeight)
}

private fun LazyGridState.rowHeight(): Int = layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 0

@Preview(name = "Полоса", heightDp = 400)
@Composable
private fun FastScrollbarPreview() {
    val state = rememberLazyGridState()
    MftlrsTheme {
        Surface {
            MftlrsFastScrollbar(state = state, columnCount = 1) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(1),
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(100) { index ->
                        Text(text = "Элемент $index", modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}
