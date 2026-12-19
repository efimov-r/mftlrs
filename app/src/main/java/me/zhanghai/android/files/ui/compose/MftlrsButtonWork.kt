/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.zhanghai.android.files.R
import me.zhanghai.android.files.log.Logger
import kotlin.math.roundToInt

private val log = Logger("Load")

private val SPINNER_SIZE = 20.dp
private val SPINNER_STROKE_WIDTH = 2.dp

// Проявление работы с первого кадра после нажатия, медленно в начале (квадрат времени): к 0,1 с — 8 %, к 0,2 с — 33 %.
// Быстрый ответ его почти не показывает, долгий — без паузы и без скачка (владелец, 2026-12-19: пауза 0,2 с, а потом
// крутилка разом выглядели как лаг; так же проявляются заготовки строк)
private const val APPEAR_MILLIS = 350
private val APPEAR_EASING = Easing { it * it }

// Проявилась целиком — видна не меньше, как крутилка блока (LoadSpinnerTiming): иначе мелькнёт
private const val MIN_SHOWN_MILLIS = 500L
private const val FADE_MILLIS = 150 // как у крутилки блока

/**
 * Окно ждёт результата нажатия (владелец, 2026-12-19): форма сервера, создание ссылок, «Изменить цель», ярлык.
 * Состояние — из [rememberMftlrsButtonWork], передаётся окну с кнопками ([MftlrsChoice], `MftlrsPageInput`): главная
 * кнопка показывает работу, кнопка с `whileWorking` плавно становится другой («Отменить»).
 *
 * [isBusy] — окно ждёт: главная кнопка нажатий не принимает и держит вид нажатой, а окно показывает то, что было до
 * нажатия ([rememberMftlrsHeld]): ответ — ошибка, «Повторить» — появляется разом. [progress] — насколько видна работа,
 * от 0 до 1: с нажатия растёт за 0,35 с, медленно в начале (текст гаснет, крутилка проявляется, фон темнеет глубже
 * нажатия); ответ пришёл раньше — плавно назад за 0,15 с; проявилась целиком — держится не меньше 0,5 с. Окно
 * закрылось — работа уходит вместе с ним
 */
@Stable
class MftlrsButtonWork internal constructor(val isBusy: Boolean, private val progressState: State<Float>) {
    // Читать в слое (graphicsLayer) — без перекомпоновки на каждом кадре
    val progress: Float
        get() = progressState.value

    companion object {
        val IDLE = MftlrsButtonWork(isBusy = false, progressState = mutableFloatStateOf(0f))
    }
}

// isWorking — окно ждёт результата нажатия (из ViewModel: соединение, создание…; и успех, пока окно уходит)
@Composable
fun rememberMftlrsButtonWork(isWorking: Boolean): MftlrsButtonWork {
    val progress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }
    val shownMark = remember { longArrayOf(0L) }

    LaunchedEffect(isWorking) {
        if (isWorking) {
            isHolding = false
            if (progress.value < 1f) {
                val millis = ((1f - progress.value) * APPEAR_MILLIS).roundToInt()
                progress.animateTo(1f, tween(millis, easing = APPEAR_EASING))
                shownMark[0] = SystemClock.uptimeMillis()
                log.d { "Крутилка кнопки: видна" }
            }
        } else if (progress.value > 0f) {
            if (progress.value >= 1f) {
                isHolding = true
                delay(shownMark[0] + MIN_SHOWN_MILLIS - SystemClock.uptimeMillis())
                isHolding = false
            }
            progress.animateTo(0f, tween(FADE_MILLIS))
            log.d { "Крутилка кнопки: скрыта" }
        }
    }
    return MftlrsButtonWork(isBusy = isWorking || isHolding, progressState = progress.asState())
}

// value, каким оно было, пока окно не ждало: ошибка прошлой попытки и прочее, что зависит от ответа, не меняется, пока
// окно ждёт, — меняется разом, когда крутилка уходит
@Composable
fun <T> rememberMftlrsHeld(value: T, work: MftlrsButtonWork): T {
    val holder = remember { HeldValue(value) }
    if (!work.isBusy) holder.value = value
    return holder.value
}

private class HeldValue<T>(var value: T)

// Подпись по очереди: текст — первая половина progress, работа (крутилка, workText) — вторая
private val MftlrsButtonWork.textAlpha: Float
    get() = (1f - 2f * progress).coerceAtLeast(0f)

private val MftlrsButtonWork.workAlpha: Float
    get() = (2f * progress - 1f).coerceAtLeast(0f)

/**
 * Подпись кнопки: [text] и невидимые [otherTexts] — другие тексты, которые эта кнопка показывает в окне («Создать» и
 * «Повторить»): кнопка берёт ширину и высоту самого большого и не меняет размер, когда текст сменится (владелец,
 * 2026-12-19). Тексты меряются при каждой разметке — язык, размер шрифта и ширина окна учтены сами. Пока окно ждёт —
 * по [MftlrsButtonWork.progress] по очереди: первую половину гаснет текст, вторую проявляется [workText] или, без него,
 * крутилка цвета текста по центру (вместе они наползали бы друг на друга); текст остаётся в разметке прозрачным —
 * размер тот же. TalkBack читает видимое: [text], у работающей — [workText] или «Загрузка…»
 */
@Composable
fun MftlrsButtonLabel(
    text: String,
    otherTexts: List<String> = emptyList(),
    work: MftlrsButtonWork = MftlrsButtonWork.IDLE,
    workText: String? = null,
) {
    val isWorkDrawn by remember(work) { derivedStateOf { work.progress > 0.5f } }
    val loading = stringResource(R.string.loading)
    val description = if (work.isBusy && workText != null) workText else text

    Box(
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = description
            if (work.isBusy && workText == null) stateDescription = loading
        },
        contentAlignment = Alignment.Center,
    ) {
        (otherTexts + listOfNotNull(workText)).distinct().forEach {
            if (it != text) {
                Text(
                    text = it,
                    modifier = Modifier.graphicsLayer { alpha = if (it == workText) work.workAlpha else 0f },
                    textAlign = TextAlign.Center,
                )
            }
        }
        Text(
            text = text,
            modifier = Modifier.graphicsLayer { alpha = work.textAlpha },
            textAlign = TextAlign.Center,
        )
        if (workText == null && isWorkDrawn) {
            val color = LocalContentColor.current
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = work.workAlpha },
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(SPINNER_SIZE),
                    color = color,
                    strokeWidth = SPINNER_STROKE_WIDTH,
                )
            }
        }
    }
}
