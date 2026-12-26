/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import me.zhanghai.android.files.ui.compose.PRESS_GUARD_MILLIS
import me.zhanghai.android.files.ui.compose.PressGuard

// Защита окна от случайного второго тапа: страница, показанная меньше PRESS_GUARD_MILLIS назад, и закрытое окно, пока
// уходит, нажатий не принимают. topId — верхняя страница окна прямо сейчас, null — окно закрыто: по стеку, а не по
// кадру — тап приходит и раньше, чем окно перерисуется
internal class PagePressGuard(private val topId: () -> Long?) : PressGuard {
    private var shownId: Long? = null
    private var shownMillis = 0L

    // Страница id на экране с millis (uptime)
    fun onShown(id: Long?, millis: Long) {
        shownId = id
        shownMillis = millis
    }

    override fun canPress(millis: Long): Boolean {
        val topId = topId() ?: return false
        return topId == shownId && millis - shownMillis >= PRESS_GUARD_MILLIS
    }
}
