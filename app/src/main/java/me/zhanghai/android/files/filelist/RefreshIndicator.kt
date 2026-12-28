/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.log.Logger

private val log = Logger("FileList")

// Перечитывание без просьбы пользователя короче — без кружка: на своей памяти его почти не будет, на сервере — будет
private const val REREAD_SHOW_DELAY_MILLIS = 500L

// Подобрано владельцем на глаз: 1; 1,2 и 1,6 с — хуже. Крутилка Material 3 делает рывок раз в 1,5 с (0–0,3 с, 1,5–1,8 с):
// в 1,5 с кружок уходит, отработав один рывок и спокойное вращение после него
private const val MIN_SHOWN_MILLIS = 1_500L

// Крутящийся «Обновить» докручивает оборот сам, но начало работы должно попасть хотя бы в один кадр: сервер, который
// отказывает сразу, отвечает за несколько мс — тап остался бы без ответа
private const val MIN_SPINNING_MILLIS = 100L

/**
 * Показ обновления готового списка: по просьбе пользователя ([showNow] — жест, «Обновить», Ctrl+R) — сразу; сам, пока
 * готовый список перечитывается ([setRereading] — изменение папки, тихое чтение после перехода из кэша), — если чтение
 * идёт дольше [REREAD_SHOW_DELAY_MILLIS]. Появился — виден, пока идёт чтение, и, если [hasMinShown] (кружок поверх
 * списка), не меньше [MIN_SHOWN_MILLIS] с появления (повторная просьба — отсчёт заново); крутящемуся «Обновить» — на
 * панели или на отметке «Список не обновлён» — хватает [MIN_SPINNING_MILLIS]. [onChange] — при появлении и уходе
 */
internal class RefreshIndicator(
    private val scope: CoroutineScope,
    private val hasMinShown: () -> Boolean,
    private val onChange: (isShown: Boolean) -> Unit,
) {
    var isShown = false
        private set
    private var shownMillis = 0L
    private var isRereading = false
    private var isAwaitingRead = false // показан по просьбе, а чтение ещё не началось: без минимума погас бы сразу
    private var timer: Job? = null // не виден — до появления, виден — до ухода

    fun showNow() {
        isAwaitingRead = true
        setShown(true)
        update()
    }

    fun setRereading(rereading: Boolean) {
        if (rereading) isAwaitingRead = false
        if (rereading == isRereading) return
        isRereading = rereading
        update()
    }

    // Скрыть сразу: другая папка или поиск — прежнее чтение уже ни при чём; отметка «Список не обновлён» появилась или
    // ушла — работу показывал другой значок
    fun reset() {
        isRereading = false
        isAwaitingRead = false
        timer?.cancel()
        setShown(false)
    }

    private fun update() {
        timer?.cancel()
        timer = when {
            isShown && !isRereading -> {
                // Чтение так и не началось (папка читается с нуля) — уйти не позже минимума
                val minShownMillis = if (hasMinShown() || isAwaitingRead) MIN_SHOWN_MILLIS else MIN_SPINNING_MILLIS
                after(shownMillis + minShownMillis - SystemClock.uptimeMillis()) { setShown(false) }
            }
            !isShown && isRereading -> after(REREAD_SHOW_DELAY_MILLIS) { setShown(true) }
            else -> null // виден, пока идёт чтение; не виден и не читается — ждать нечего
        }
    }

    private fun after(millis: Long, action: () -> Unit): Job =
        scope.launch {
            delay(millis)
            action()
        }

    private fun setShown(shown: Boolean) {
        if (shown) shownMillis = SystemClock.uptimeMillis()
        if (shown == isShown) return
        isShown = shown
        log.d {
            val what = if (shown) "показан" else "скрыт через ${SystemClock.uptimeMillis() - shownMillis} мс"
            "Кружок обновления: $what"
        }
        onChange(shown)
    }
}
