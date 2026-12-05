/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Смена порядка строк LazyColumn перетаскиванием за ручку: строка едет под пальцем поверх соседних, они расступаются, у
// края список прокручивается; отпустили — строка доезжает до места. Порядок на экране — arrange(), сохраняет
// вызывающий в onMove после отпускания; касание прервано — порядок как был
@Composable
fun rememberMftlrsReorderState(listState: LazyListState, onMove: (from: Int, to: Int) -> Unit): MftlrsReorderState {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val state = remember(listState) { MftlrsReorderState(listState, scope, haptic) }
    state.onMove = onMove
    return state
}

@Stable
class MftlrsReorderState internal constructor(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val haptic: HapticFeedback,
) {
    // Индексы — в списке, отданном arrange(). Должен сразу поменять этот список: иначе кадр со старым порядком
    internal var onMove: (from: Int, to: Int) -> Unit = { _, _ -> }

    private var draggedKey: Any? by mutableStateOf(null)
    private var targetIndex by mutableIntStateOf(-1) // место перетаскиваемой строки в порядке на экране
    private var dragStartOffset = 0 // верх строки в окне списка при начале перетаскивания
    private var dragDelta by mutableFloatStateOf(0f)

    private var settlingKey: Any? by mutableStateOf(null) // отпущенная строка доезжает до места
    private var settleOffset by mutableFloatStateOf(0f)
    private var settleJob: Job? = null

    // С последнего arrange(): исходный порядок и порядок на экране
    private var sourceKeys: List<Any> = emptyList()
    private var arrangedKeys: List<Any> = emptyList()

    // Порядок для показа: перетаскиваемая строка — уже на новом месте. key — тот же, что у строк LazyColumn
    fun <T> arrange(items: List<T>, key: (T) -> Any): List<T> {
        sourceKeys = items.map(key)
        val draggedKey = draggedKey
        val from = if (draggedKey != null) sourceKeys.indexOf(draggedKey) else -1
        val arranged = if (from == -1) {
            items
        } else {
            items.toMutableList().apply { add(targetIndex.coerceIn(0, lastIndex), removeAt(from)) }
        }
        arrangedKeys = arranged.map(key)
        return arranged
    }

    // Строка поднята: перетаскивается или доезжает до места
    fun isLifted(key: Any): Boolean = key == draggedKey || key == settlingKey

    internal fun offsetOf(key: Any): Float = when (key) {
        draggedKey -> itemInfo(key)?.let { dragStartOffset + dragDelta - it.offset } ?: 0f
        settlingKey -> settleOffset
        else -> 0f
    }

    internal fun startDrag(key: Any): Boolean {
        val info = itemInfo(key) ?: return false
        val index = arrangedKeys.indexOf(key)
        if (index == -1) return false

        settleJob?.cancel()
        settlingKey = null
        draggedKey = key
        targetIndex = index
        dragStartOffset = info.offset
        dragDelta = 0f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    internal fun dragBy(delta: Float) {
        val key = draggedKey ?: return
        dragDelta += delta
        val info = itemInfo(key) ?: return
        val layoutInfo = listState.layoutInfo
        val top = dragStartOffset + dragDelta
        val middle = (top + info.size / 2f).toInt()

        val target = layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != key && middle in it.offset until it.offset + it.size && it.key in arrangedKeys
        }
        if (target != null) {
            // LazyColumn держит первую видимую строку по ключу: без этого список прокрутился бы вслед за переехавшей
            if (info.index == listState.firstVisibleItemIndex || target.index == listState.firstVisibleItemIndex) {
                listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            }
            targetIndex = arrangedKeys.indexOf(target.key)
            return
        }

        // Строка вышла за край (снизу — за отступ под панелью навигации) — прокрутить на столько же
        val overscroll = when {
            delta > 0 -> (top + info.size - layoutInfo.viewportEndOffset + layoutInfo.afterContentPadding)
                .coerceAtLeast(0f)
            delta < 0 -> top.coerceAtMost(0f)
            else -> 0f
        }
        if (overscroll != 0f) scope.launch { listState.scrollBy(overscroll) }
    }

    internal fun endDrag(isDropped: Boolean) {
        val key = draggedKey ?: return
        val from = sourceKeys.indexOf(key)
        val to = targetIndex
        val offset = offsetOf(key)

        if (isDropped && from != -1 && from != to) onMove(from, to)
        draggedKey = null
        if (!isDropped) return

        settlingKey = key
        settleOffset = offset
        settleJob = scope.launch {
            animate(offset, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                settleOffset = value
            }
            settlingKey = null
        }
    }

    // Сдвиг без перетаскивания — действия TalkBack; false — дальше некуда
    internal fun canMoveBy(key: Any, offset: Int): Boolean {
        val from = sourceKeys.indexOf(key)
        return from != -1 && from + offset in sourceKeys.indices
    }

    internal fun moveBy(key: Any, offset: Int) {
        if (draggedKey != null || !canMoveBy(key, offset)) return
        val from = sourceKeys.indexOf(key)
        onMove(from, from + offset)
    }

    private fun itemInfo(key: Any): LazyListItemInfo? = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
}

// Модификатор строки: поднятая — под пальцем поверх соседних, остальные расступаются
fun LazyItemScope.mftlrsReorderItem(state: MftlrsReorderState, key: Any): Modifier =
    if (state.isLifted(key)) {
        Modifier
            .zIndex(1f)
            .graphicsLayer { translationY = state.offsetOf(key) }
    } else {
        Modifier.animateItem()
    }

// Действия TalkBack у строки — «Переместить выше» и «Переместить ниже»: перетащить с TalkBack нельзя
fun Modifier.mftlrsReorderActions(
    state: MftlrsReorderState,
    key: Any,
    moveUpLabel: String,
    moveDownLabel: String,
): Modifier =
    semantics {
        customActions = buildList {
            if (state.canMoveBy(key, -1)) add(CustomAccessibilityAction(moveUpLabel) { state.moveBy(key, -1); true })
            if (state.canMoveBy(key, 1)) add(CustomAccessibilityAction(moveDownLabel) { state.moveBy(key, 1); true })
        }
    }

// Ручка строки: касание не нажимает строку и не тянет панель; перетаскивание — после сдвига пальца на порог
fun Modifier.mftlrsReorderHandle(state: MftlrsReorderState, key: Any): Modifier =
    pointerInput(state, key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            var overSlop = 0f
            val slopChange = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                overSlop = over
            } ?: return@awaitEachGesture
            if (!state.startDrag(key)) return@awaitEachGesture

            state.dragBy(overSlop)
            var isDropped = false
            try {
                isDropped = verticalDrag(slopChange.id) { change ->
                    state.dragBy(change.positionChange().y)
                    change.consume()
                }
            } finally {
                state.endDrag(isDropped)
            }
        }
    }
