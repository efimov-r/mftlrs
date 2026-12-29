/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.graphics.Insets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.zhanghai.android.files.ui.compose.PressGuard
import me.zhanghai.android.files.ui.compose.guardPresses

private const val SHOW_DURATION_MILLIS = 400
private const val HIDE_DURATION_MILLIS = 300
private const val DISMISS_PROGRESS = 0.5f // отпустили ниже середины — панель закрывается
// Бросок: панель закрывается, если по инерции за это время ушла бы ниже середины, — как у BottomSheetBehavior. Порог
// одной скорости (125 dp/с у SheetState) закрывал панель от случайного взмаха на полстроки
private const val FLING_PROJECTION_SECONDS = 0.2f
private const val Z_INDEX = 1f

private val SHEET_MAX_WIDTH = 640.dp // BottomSheetDefaults.SheetMaxWidth
// Бросок считается, только если панель утянули хотя бы на столько (больше строки 56 dp): резкий взмах на полстроки
// даёт ~3500 dp/с — по одной инерции закрыл бы и его
private val FLING_MIN_DISTANCE = 80.dp

// Панель снизу — контейнер стека в узком окне. Слой в окне экрана, а не своё окно (как ModalBottomSheet): затемнение
// растёт вместе с выездом панели, панель останавливается под строкой состояния, строка остаётся затемнённой. Высота —
// по содержимому (страница FULL — до строки состояния). Фон — до низа экрана, под панелью навигации; отступ снизу
// (панель навигации, клавиатура) ставит содержимое: у каждой страницы свой. Свайп вниз (по ручке, по содержимому или по списку,
// который был в начале уже при касании) и тап по фону вызывают onDismissRequest, «Назад» — onBack; visible = false убирает панель с
// анимацией. isDismissible = false — панель не тянется вниз, тап по фону ничего не делает. isDraggedByContent = false —
// то, что прокручивается, панель не тянет: только ручка, шапка и другие места без прокрутки. isHidden (при visible =
// false) — панель ушла под вопрос по центру: затемнение остаётся. awaitsDrawn — анимация появления ждёт первых кадров.
// Поверх соседей — через zIndex
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageSheet(
    visible: Boolean,
    isHidden: Boolean,
    awaitsDrawn: Boolean,
    isDismissible: Boolean,
    isDraggedByContent: Boolean,
    pressGuard: PressGuard,
    onDismissRequest: () -> Unit,
    onBack: () -> Unit,
    windowInsets: Insets, // px: сверху — строка состояния, по бокам — панели; низ — у содержимого
    scrimAlpha: Float,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val motion = remember { SheetMotion(scope) }
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val currentOnBack by rememberUpdatedState(onBack)
    var isShown by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (visible) {
            isShown = true
            if (awaitsDrawn) awaitPageDialogDrawn()
            motion.animateTo(1f, SHOW_DURATION_MILLIS)
        } else if (isShown) {
            motion.animateTo(0f, HIDE_DURATION_MILLIS) { isShown = false }
        }
    }

    // Затемнение на время вопроса над спрятанной панелью. Панель вернулась — держится, пока она не выедет целиком:
    // вопрос уходит вдвое быстрее, и фон между ними мигал бы. Закрыли всё — гаснет вместе с вопросом
    val heldScrim = remember { Animatable(0f) }
    val isScrimHeld by remember { derivedStateOf { heldScrim.value > 0f } }
    LaunchedEffect(visible, isHidden) {
        when {
            isHidden -> {
                heldScrim.snapTo(maxOf(heldScrim.value, motion.progress))
                heldScrim.animateTo(1f, tween(PAGE_DIALOG_SHOW_MILLIS, easing = FastOutSlowInEasing))
            }
            !visible -> heldScrim.animateTo(0f, tween(PAGE_DIALOG_HIDE_MILLIS, easing = FastOutSlowInEasing))
            heldScrim.value > 0f -> {
                snapshotFlow { motion.progress }.first { it >= 1f }
                heldScrim.snapTo(0f)
            }
        }
    }
    val scrimColor = MaterialTheme.colorScheme.scrim
    val scrimModifier = Modifier
        .fillMaxSize()
        .drawBehind { drawRect(scrimColor, alpha = scrimAlpha * maxOf(motion.progress, heldScrim.value)) }

    if (!isShown) {
        if (isScrimHeld) Spacer(modifier = Modifier.zIndex(Z_INDEX).then(scrimModifier))
        return
    }

    // Появляется в композиции позже остальных — срабатывает первым
    BackHandler(enabled = visible) { currentOnBack() }

    val density = LocalDensity.current
    val flingMinDistance = with(density) { FLING_MIN_DISTANCE.toPx() }
    // Палец отпустил панель: закрыть или вернуть. Уже закрытую (уходит) — только довести до конца
    val settle = { velocity: Float ->
        when {
            !visible -> motion.animateTo(0f, HIDE_DURATION_MILLIS) { isShown = false }
            isSheetDismissed(motion.progress, velocity, motion.height, flingMinDistance) -> currentOnDismissRequest()
            else -> motion.animateTo(1f, SHOW_DURATION_MILLIS)
        }
    }
    val currentSettle by rememberUpdatedState(settle)
    val isScrollDragging by rememberUpdatedState(visible && isDismissible && isDraggedByContent)
    // Уходящую панель не подхватить: иначе палец останавливает анимацию ухода
    val nestedScroll = remember(motion) {
        SheetNestedScroll(motion, isEnabled = { isScrollDragging }) { currentSettle(it) }
    }
    val (left, top, right) = with(density) {
        listOf(windowInsets.left.toDp(), windowInsets.top.toDp(), windowInsets.right.toDp())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(Z_INDEX)
            .guardPresses(pressGuard),
    ) {
        Box(modifier = scrimModifier.pointerInput(Unit) { detectTapGestures { currentOnDismissRequest() } })
        // Вне панели касания проходят к затемнению
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = left, top = top, end = right),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = SHEET_MAX_WIDTH)
                    .fillMaxWidth()
                    .onSizeChanged { motion.height = it.height }
                    .graphicsLayer { translationY = (1f - motion.progress) * size.height }
                    // Новое касание — список снова может тянуть панель; Initial: до списка, касание не забирает
                    .pointerInput(nestedScroll) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            nestedScroll.onGestureStart()
                        }
                    }
                    .nestedScroll(nestedScroll)
                    .draggable(
                        state = rememberDraggableState { motion.dragBy(it) },
                        orientation = Orientation.Vertical,
                        enabled = visible && isDismissible,
                        onDragStopped = { currentSettle(it) },
                    ),
                shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column {
                    BottomSheetDefaults.DragHandle(modifier = Modifier.align(Alignment.CenterHorizontally))
                    content()
                }
            }
        }
    }
}

// Положение панели: 0 — спрятана, 1 — открыта. Пальцем — сразу, иначе — анимацией
private class SheetMotion(private val scope: CoroutineScope) {
    var progress by mutableFloatStateOf(0f)
        private set
    var height = 0 // px
    private var job: Job? = null

    fun animateTo(target: Float, durationMillis: Int, onEnd: () -> Unit = {}) {
        job?.cancel()
        job = scope.launch {
            animate(
                initialValue = progress,
                targetValue = target,
                animationSpec = tween(durationMillis, easing = FastOutSlowInEasing),
            ) { value, _ -> progress = value }
            onEnd()
        }
    }

    // delta > 0 — палец вниз; возвращает сдвиг, который забрала панель
    fun dragBy(delta: Float): Float {
        if (height == 0) return 0f

        job?.cancel()
        val old = progress
        progress = (progress - delta / height).coerceIn(0f, 1f)
        return (old - progress) * height
    }
}

// Куда панель долетела бы по инерции: ниже середины — закрыть. Утянули меньше flingMinDistance — скорость не считается,
// решает положение. velocity — px/с, больше нуля — вниз; height, flingMinDistance — px
internal fun isSheetDismissed(progress: Float, velocity: Float, height: Int, flingMinDistance: Float): Boolean {
    if (height <= 0) return progress < DISMISS_PROGRESS
    val dragged = (1f - progress) * height
    val projected = if (dragged >= flingMinDistance) progress - velocity * FLING_PROJECTION_SECONDS / height else progress
    return projected < DISMISS_PROGRESS
}

// Список внутри панели тянет её вниз, только если был в начале уже при касании, — как в iOS: долистал до начала —
// панель стоит до нового касания. Недотянутую панель движение вверх сначала поднимает обратно
private class SheetNestedScroll(
    private val motion: SheetMotion,
    private val isEnabled: () -> Boolean,
    private val onSettle: (velocity: Float) -> Unit,
) : NestedScrollConnection {
    private var isListScrolled = false // список прокрутился за это касание
    private var isSheetDragged = false // панель сдвинулась за это касание

    fun onGestureStart() {
        isListScrolled = false
        isSheetDragged = false
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (isEnabled() && available.y < 0 && motion.progress < 1f) {
            dragSheet(available.y)
        } else {
            Offset.Zero
        }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        // Список прокрутился до того, как панель сдвинулась: тянуть её за это касание уже нельзя. Прокрутка после
        // сдвига (панель вернули вверх, остаток ушёл списку) не считается
        if (consumed.y != 0f && !isSheetDragged) isListScrolled = true
        return if (isEnabled() && available.y > 0 && !isListScrolled) dragSheet(available.y) else Offset.Zero
    }

    private fun dragSheet(delta: Float): Offset {
        val dragged = motion.dragBy(delta)
        if (dragged != 0f) isSheetDragged = true
        return Offset(0f, dragged)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!isEnabled() || motion.progress >= 1f) return Velocity.Zero

        onSettle(available.y)
        return available
    }
}
