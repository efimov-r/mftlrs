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

/**
 * Кружок обновления готового списка: по просьбе пользователя ([showNow] — жест, «Обновить», Ctrl+R) — сразу; сам, пока
 * готовый список перечитывается ([setRereading] — изменение папки, тихое чтение после перехода из кэша), — если чтение
 * идёт дольше [REREAD_SHOW_DELAY_MILLIS]. Появился — виден, пока идёт чтение, и не меньше [MIN_SHOWN_MILLIS] с появления
 * (повторная просьба — отсчёт заново). [onChange] — при появлении и уходе
 */
internal class RefreshIndicator(
    private val scope: CoroutineScope,
    private val onChange: (isShown: Boolean) -> Unit,
) {
    var isShown = false
        private set
    private var shownMillis = 0L
    private var isRereading = false
    private var timer: Job? = null // не виден — до появления, виден — до ухода

    fun showNow() {
        setShown(true)
        update()
    }

    fun setRereading(rereading: Boolean) {
        if (rereading == isRereading) return
        isRereading = rereading
        update()
    }

    // Другая папка или поиск: прежнее чтение уже ни при чём
    fun reset() {
        isRereading = false
        timer?.cancel()
        setShown(false)
    }

    private fun update() {
        timer?.cancel()
        timer = when {
            isShown && !isRereading -> after(shownMillis + MIN_SHOWN_MILLIS - SystemClock.uptimeMillis()) {
                setShown(false)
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
