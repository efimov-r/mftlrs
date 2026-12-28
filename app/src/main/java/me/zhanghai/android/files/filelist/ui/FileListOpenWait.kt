/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.ui.compose.LOAD_SPINNER_DELAY_MILLIS
import me.zhanghai.android.files.ui.theme.MFTLRS_SCRIM_ALPHA

private val log = Logger("FileList")

// Как у кнопки с крутилкой (MftlrsButtonWork): с тапа, медленно в начале — к 0,1 с 8 %, к 0,2 с 33 %
private const val DIM_APPEAR_MILLIS = 350
private val DIM_APPEAR_EASING = Easing { it * it }
private const val SPINNER_FADE_MILLIS = 150
private const val LEAVE_MILLIS = 150 // окно выбора закрыли — наше гаснет вместе с системным
internal const val OPEN_WAIT_MAX_MILLIS = 10_000L // чужое окно так и не взяло фокус

internal enum class OpenWaitPhase {
    IDLE,
    WAITING, // запрос открытия у системы, наше окно впереди: затемнение растёт, крутилка — с 0,2 с
    FROZEN, // фокус у чужого окна: крутилки нет, затемнение стоит, где было, — системное нарастает поверх без моргания
    LEAVING, // наше окно снова впереди: затемнение гаснет
}

// Страховка (decisions.md, «Индикаторы загрузки…»; todo, пункт 17, шаг 8): файл открывается в другом окне (приложение,
// окно выбора, установщик, свои просмотрщики), а наше всё ещё впереди — затемнение всего окна с крутилкой по центру,
// касания закрыты. Точный момент системного затемнения не узнать — только потерю фокуса нашего окна. Сигналы — из
// FileListActivity: start, onLaunchFailed, фокус, onPause, onResume, onStop
@Stable
internal class FileListOpenWait {
    var phase by mutableStateOf(OpenWaitPhase.IDLE)
        private set

    private var startMillis = 0L
    private var isPausedSinceStart = false // система начала запуск: onResume после этого — наше окно снова впереди

    val isBlockingTouches: Boolean
        get() = phase == OpenWaitPhase.WAITING || phase == OpenWaitPhase.FROZEN

    // Запрос открытия отдан системе
    fun start(millis: Long) {
        log.d { "Открытие в другом окне: ждём его" }
        phase = OpenWaitPhase.WAITING
        startMillis = millis
        isPausedSinceStart = false
    }

    // Открыть нечем — затемнение снять сразу: «Открыть как…» (OpenAsPage) или тост покажет FileListActivity
    fun onLaunchFailed() {
        if (phase == OpenWaitPhase.IDLE) return
        log.d { "Открытие в другом окне: открыть нечем" }
        phase = OpenWaitPhase.IDLE
    }

    fun onFocusLost(millis: Long) {
        if (phase != OpenWaitPhase.WAITING) return
        log.d { "Открытие в другом окне: фокус ушёл через ${millis - startMillis} мс" }
        phase = OpenWaitPhase.FROZEN
    }

    // Окно выбора закрыли (или ушла шторка) — гаснет вместе с системным
    fun onFocusGained() {
        if (phase != OpenWaitPhase.FROZEN) return
        log.d { "Открытие в другом окне: фокус вернулся — затемнение гаснет" }
        phase = OpenWaitPhase.LEAVING
    }

    fun onPause() {
        if (isBlockingTouches) isPausedSinceStart = true
    }

    // Запуск не вышел (приложение упало, не показавшись) или окно выбора закрыли раньше, чем вернулся фокус
    fun onResume() {
        if (phase == OpenWaitPhase.FROZEN || phase == OpenWaitPhase.WAITING && isPausedSinceStart) {
            log.d { "Открытие в другом окне: наше окно снова впереди — затемнение гаснет" }
            phase = OpenWaitPhase.LEAVING
        }
    }

    // Чужое окно закрыло наше целиком — снять сразу: при возврате ни затемнения, ни крутилки
    fun onStop() {
        if (phase == OpenWaitPhase.IDLE) return
        log.d { "Открытие в другом окне: наше окно скрыто" }
        phase = OpenWaitPhase.IDLE
    }

    fun onTimeout() {
        if (phase != OpenWaitPhase.WAITING) return
        log.d { "Открытие в другом окне: за ${OPEN_WAIT_MAX_MILLIS / 1000} с окно не появилось — затемнение снято" }
        phase = OpenWaitPhase.LEAVING
    }

    fun onLeft() {
        if (phase == OpenWaitPhase.LEAVING) phase = OpenWaitPhase.IDLE
    }
}

// Слой поверх всего экрана (последним в FileListRoot): затемнение цвета затемнения окон и крутилка по центру. «Назад»,
// пока ждём, ничего не делает: под затемнением сменилась бы папка, а запуск всё равно не отменить
@Composable
internal fun FileListOpenWaitLayer(wait: FileListOpenWait) {
    val dim = remember { Animatable(0f) }
    val spinnerAlpha = remember { Animatable(0f) }
    val phase = wait.phase

    BackHandler(enabled = phase == OpenWaitPhase.WAITING) {}
    LaunchedEffect(phase) {
        when (phase) {
            OpenWaitPhase.WAITING -> coroutineScope {
                launch { dim.animateTo(1f, tween(DIM_APPEAR_MILLIS, easing = DIM_APPEAR_EASING)) }
                launch {
                    delay(LOAD_SPINNER_DELAY_MILLIS)
                    spinnerAlpha.animateTo(1f, tween(SPINNER_FADE_MILLIS))
                }
                launch {
                    delay(OPEN_WAIT_MAX_MILLIS)
                    wait.onTimeout()
                }
            }
            OpenWaitPhase.FROZEN -> spinnerAlpha.snapTo(0f) // затемнение остановлено отменой WAITING
            OpenWaitPhase.LEAVING -> {
                spinnerAlpha.snapTo(0f)
                dim.animateTo(0f, tween(LEAVE_MILLIS))
                wait.onLeft()
            }
            OpenWaitPhase.IDLE -> {
                dim.snapTo(0f)
                spinnerAlpha.snapTo(0f)
            }
        }
    }
    if (phase == OpenWaitPhase.IDLE) return

    val scrimColor = MaterialTheme.colorScheme.scrim
    val isSpinnerDrawn by remember { derivedStateOf { spinnerAlpha.value > 0f } }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (wait.isBlockingTouches) Modifier.consumeAllTouches() else Modifier)
            .drawBehind { drawRect(scrimColor, alpha = MFTLRS_SCRIM_ALPHA * dim.value) },
        contentAlignment = Alignment.Center,
    ) {
        if (isSpinnerDrawn) {
            val loading = stringResource(R.string.loading)
            CircularProgressIndicator(
                modifier = Modifier
                    .graphicsLayer { alpha = spinnerAlpha.value }
                    .semantics { contentDescription = loading },
            )
        }
    }
}

private fun Modifier.consumeAllTouches(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
