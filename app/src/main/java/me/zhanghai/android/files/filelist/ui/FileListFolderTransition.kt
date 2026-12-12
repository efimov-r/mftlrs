/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.filelist.FileListUiState

// Сдвиг экрана при смене папки — при настройке «Листание папок свайпом» (decisions.md, «Листание папок свайпом по
// крошкам»). Тап по крошке со списком в кэше — полный сдвиг: прежняя папка уезжает, новая въезжает с другой стороны
// (крошка правее — справа), дальняя крошка — как соседняя. Прежняя — второй список по её данным и прокрутке, только на
// время сдвига: снимков экрана нет. Открытие папки и «Назад» — короткий сдвиг новой папки на 30 dp с проявлением. Кто
// меняет папку, заранее говорит как (slide, expectShift); сдвиг начинается в том кадре, где содержимое уже другой папки
// (Content.directory), — без кадра новой папки на месте до начала

private const val SLIDE_MILLIS = 300
private const val SHIFT_MILLIS = 200
private val SHIFT_DISTANCE = 30.dp
private const val EXPECT_TIMEOUT_MILLIS = 1000L // папка так и не сменилась (открылся файл, ошибка) — без сдвига

internal enum class FolderTransitionKind { SLIDE, SHIFT }

// Прежняя папка при полном сдвиге: что было на экране и где прокручено
internal class FolderTransitionOutgoing(val content: FileListUiState.Content, val scrollPosition: ScrollPosition)

@Stable
internal class FolderTransitionState(private val scope: CoroutineScope) {
    // Доля читается при отрисовке: кадр сдвига перерисовывает слои, без перекомпоновки
    internal var kind by mutableStateOf<FolderTransitionKind?>(null)
        private set
    internal var direction = 1 // 1 — новая папка справа (вглубь), -1 — слева
        private set
    internal var progress by mutableFloatStateOf(1f)
        private set
    internal var outgoing by mutableStateOf<FolderTransitionOutgoing?>(null)
        private set
    internal var isHolding by mutableStateOf(false) // прежняя поверх на месте, пока не пришла новая папка
        private set

    private class Expected(val kind: FolderTransitionKind, val direction: Int, val from: Path?, val millis: Long)

    private var expected: Expected? = null
    private var shownDirectory: Path? = null
    private var run = 0 // отменённая анимация не убирает следующую
    private var job: Job? = null

    // Открытие папки (1) и «Назад» (-1)
    fun expectShift(direction: Int) {
        expected = Expected(FolderTransitionKind.SHIFT, direction, shownDirectory, SystemClock.uptimeMillis())
    }

    // Прежняя папка встаёт поверх на месте сразу, до перехода: кадр тапа строит её список, кадр новой папки — свой
    fun slide(direction: Int, outgoing: FolderTransitionOutgoing, navigate: () -> Unit) {
        val current = ++run
        job?.cancel()
        kind = FolderTransitionKind.SLIDE
        this.direction = direction
        progress = 0f
        this.outgoing = outgoing
        isHolding = true
        val expectation = Expected(FolderTransitionKind.SLIDE, direction, shownDirectory, SystemClock.uptimeMillis())
        expected = expectation
        job = scope.launch {
            delay(EXPECT_TIMEOUT_MILLIS)
            if (run == current && expected === expectation) {
                expected = null
                clear()
            }
        }
        navigate()
    }

    // Из SideEffect: кадр с новой папкой ещё не нарисован — доля 0 успевает к нему
    internal fun onDirectory(directory: Path?) {
        if (directory == shownDirectory) return
        val previous = shownDirectory
        shownDirectory = directory
        val expectation = expected
        expected = null
        if (expectation == null || previous == null || expectation.from != previous ||
            SystemClock.uptimeMillis() - expectation.millis > EXPECT_TIMEOUT_MILLIS) {
            ++run
            job?.cancel()
            clear()
            return
        }
        start(expectation)
    }

    private fun start(expectation: Expected) {
        val current = ++run
        job?.cancel()
        kind = expectation.kind
        direction = expectation.direction
        progress = 0f
        isHolding = false
        if (expectation.kind == FolderTransitionKind.SHIFT) outgoing = null
        val millis = if (expectation.kind == FolderTransitionKind.SLIDE) SLIDE_MILLIS else SHIFT_MILLIS
        job = scope.launch {
            try {
                animate(0f, 1f, animationSpec = tween(millis)) { value, _ -> progress = value }
            } finally {
                if (run == current) clear()
            }
        }
    }

    private fun clear() {
        kind = null
        progress = 1f
        outgoing = null
        isHolding = false
    }
}

@Composable
internal fun rememberFolderTransitionState(): FolderTransitionState {
    val scope = rememberCoroutineScope()
    return remember(scope) { FolderTransitionState(scope) }
}

// Содержимое экрана (список) со сдвигом; content — список по данным и своей прокрутке. Выключено — список как есть.
// Обрезано по своей области: в широком окне не заезжает на панель мест
@Composable
internal fun FileListFolderTransition(
    state: FolderTransitionState,
    content: FileListUiState.Content,
    gridState: LazyGridState,
    isEnabled: Boolean,
    list: @Composable (content: FileListUiState.Content, gridState: LazyGridState) -> Unit,
) {
    SideEffect { state.onDirectory(content.directory) }
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
        val incomingModifier = if (isEnabled) {
            Modifier.graphicsLayer {
                val fraction = 1f - state.progress
                // Прозрачность — без отдельного буфера: строки не перекрываются
                compositingStrategy = CompositingStrategy.ModulateAlpha
                when (state.kind) {
                    FolderTransitionKind.SLIDE -> {
                        translationX = sign * state.direction * size.width * fraction
                        alpha = if (state.isHolding) 0f else 1f
                    }
                    FolderTransitionKind.SHIFT -> {
                        translationX = sign * state.direction * SHIFT_DISTANCE.toPx() * fraction
                        alpha = state.progress
                    }
                    null -> {
                        translationX = 0f
                        alpha = 1f
                    }
                }
            }
        } else {
            Modifier
        }
        Box(modifier = Modifier.fillMaxSize().then(incomingModifier)) { list(content, gridState) }

        val outgoing = state.outgoing
        if (isEnabled && outgoing != null) {
            val outgoingGridState = remember(outgoing) {
                LazyGridState(outgoing.scrollPosition.index, outgoing.scrollPosition.offset)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = -sign * state.direction * size.width * state.progress }
                    // Только картинка: касания не доходят ни до неё, ни сквозь неё; TalkBack её не видит
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                    .clearAndSetSemantics {},
            ) {
                list(outgoing.content, outgoingGridState)
            }
        }
    }
}
