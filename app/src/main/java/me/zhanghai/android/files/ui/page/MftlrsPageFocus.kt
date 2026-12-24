/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

// Какое поле страницы в фокусе — переживает смену ширины окна: после переезда (панель ↔ диалог, поворот) фокус и
// клавиатура — у того же поля, а не у первого. Поле помечается Modifier.mftlrsPageFocus(focus, key) — key уникален в
// странице. При появлении страницы фокус получает последнее поле, бывшее в фокусе; сначала — initialKey (null — никакое).
// Поля, которого уже нет (скрыто переключателем), — initialKey. Одно на страницу; лежит в хранилище записи
class MftlrsPageFocus internal constructor(private val initialKey: String?) {
    private var key: String? = initialKey
    private val requesters = HashMap<String, FocusRequester>()

    internal fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    internal fun onFocused(key: String) {
        this.key = key
    }

    internal fun restore() {
        if (!request(key) && key != initialKey) {
            request(initialKey)
        }
    }

    // Фокус в поле, которое только что появилось по нажатию (карандаш в окне конфликта)
    suspend fun moveTo(key: String) {
        withFrameNanos {} // поле размещается в этом кадре
        request(key)
    }

    // false — поля нет в композиции (скрыто переключателем) или фокус не взять
    private fun request(key: String?): Boolean = key != null && requester(key).requestFocus(FocusDirection.Enter)
}

@Composable
fun rememberMftlrsPageFocus(initialKey: String?): MftlrsPageFocus {
    val focus = rememberMftlrsPageObject("MftlrsPageFocus") { MftlrsPageFocus(initialKey) }
    LaunchedEffect(focus) {
        withFrameNanos {} // страница размещается в этом кадре; контейнер успевает снять прежний фокус
        focus.restore() // клавиатура выезжает вместе со сдвигом
    }
    return focus
}

fun Modifier.mftlrsPageFocus(focus: MftlrsPageFocus, key: String): Modifier =
    focusRequester(focus.requester(key)).onFocusChanged { if (it.isFocused) focus.onFocused(key) }
