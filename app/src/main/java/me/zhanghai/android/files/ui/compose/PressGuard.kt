/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import android.os.SystemClock
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

internal const val PRESS_GUARD_MILLIS = 300L // окно двойного тапа Android

// Защита от случайного второго тапа: то, что только что встало под палец, нажатий ещё не принимает
internal interface PressGuard {
    fun canPress(millis: Long): Boolean // millis — время самого касания (uptime), а не его обработки: кадр мог быть долгим
}

// Нажатие, которое guard не принял, до вложенного не доходит; прокрутка и свайп, начатые им, идут
internal fun Modifier.guardPresses(guard: PressGuard): Modifier =
    pointerInput(guard) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { if (it.changedToDown() && !guard.canPress(it.uptimeMillis)) it.consume() }
            }
        }
    }

// Элемент появился или сдвинулся сам (а не пальцем) — нажатий не принимает, пока движется, и ещё PRESS_GUARD_MILLIS
internal fun Modifier.guardPressesAfterMove(guard: MovedPressGuard): Modifier =
    onGloballyPositioned { guard.onPositioned(it.positionInRoot(), SystemClock.uptimeMillis()) }
        .guardPresses(guard)

// Элемент виден меньше PRESS_GUARD_MILLIS или уходит — нажатий не принимает
internal class ShownPressGuard : PressGuard {
    private var shownMillis: Long? = null // null — скрыт

    fun onVisible(isVisible: Boolean, millis: Long) {
        shownMillis = if (isVisible) shownMillis ?: millis else null
    }

    override fun canPress(millis: Long): Boolean = shownMillis?.let { millis - it >= PRESS_GUARD_MILLIS } ?: false
}

internal class MovedPressGuard : PressGuard {
    private var position: Offset? = null
    private var movedMillis = 0L

    fun onPositioned(position: Offset, millis: Long) {
        if (position == this.position) return
        this.position = position
        movedMillis = millis
    }

    override fun canPress(millis: Long): Boolean = position != null && millis - movedMillis >= PRESS_GUARD_MILLIS
}
