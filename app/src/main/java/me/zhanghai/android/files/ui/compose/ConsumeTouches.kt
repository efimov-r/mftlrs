/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

// Касания не доходят до вложенного. Свой ключ: сменив на том же месте другой pointerInput (тап по странице хранилища),
// обработчик перезапустится, а не останется прежним
internal fun Modifier.consumeTouches(): Modifier =
    pointerInput(ConsumeTouchesKey) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

private object ConsumeTouchesKey
