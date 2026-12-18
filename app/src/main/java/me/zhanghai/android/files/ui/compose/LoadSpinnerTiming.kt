/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

// Крутилка — только если ждём дольше: быстрые данные приходят без неё, без мелькания. Общая для мест, где экран ждёт
// данных
internal const val LOAD_SPINNER_DELAY_MILLIS = 200L

// Появилась — видна не меньше, иначе мелькнёт. Не 1,5 с, как у кружка поверх списка: крутилка стоит вместо данных и
// держит уже готовые
internal const val LOAD_SPINNER_MIN_SHOWN_MILLIS = 500L

/**
 * Крутилка блока, который ждёт данных ([MftlrsStatefulContent]): ждёт дольше [LOAD_SPINNER_DELAY_MILLIS] — крутилка;
 * появилась — видна не меньше [LOAD_SPINNER_MIN_SHOWN_MILLIS], даже если данные пришли раньше. Время — снаружи, в мс:
 * без часов и Compose
 */
internal class LoadSpinnerTiming {
    var isSpinnerShown = false
        private set
    private var waitStartMillis: Long? = null
    private var spinnerStartMillis = 0L

    // isWaiting — данных нет и блок их ждёт. Ответ — через сколько мс вызвать снова; null — пока isWaiting не сменится
    fun update(isWaiting: Boolean, nowMillis: Long): Long? {
        if (!isWaiting) {
            waitStartMillis = null
            if (!isSpinnerShown) return null
            val leftMillis = spinnerStartMillis + LOAD_SPINNER_MIN_SHOWN_MILLIS - nowMillis
            if (leftMillis > 0) return leftMillis
            isSpinnerShown = false
            return null
        }

        if (isSpinnerShown) return null
        val startMillis = waitStartMillis ?: nowMillis.also { waitStartMillis = it }
        val leftMillis = startMillis + LOAD_SPINNER_DELAY_MILLIS - nowMillis
        if (leftMillis > 0) return leftMillis
        isSpinnerShown = true
        spinnerStartMillis = nowMillis
        return null
    }
}
