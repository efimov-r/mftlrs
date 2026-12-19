/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.ui.unit.IntOffset
import me.zhanghai.android.files.log.Logger

private val log = Logger("FileList")

internal const val MOVE_GUARD_MILLIS = 300L

// Защита от промаха (decisions.md, «Защита от промаха…»): строка, которая встала на своё место меньше MOVE_GUARD_MILLIS
// назад — сдвинулась или появилась от смены данных, — нажатий не принимает: палец уже шёл к той, что была здесь раньше.
// Место — смещение строки в раскладке списка до смены данных и после неё: прокрутка не в счёт, строки на прежних местах
// (изменения ниже, размер файла) принимают нажатие сразу. Новая папка — все строки новые
internal class FileListMoveGuard {
    private var data: Any? = null
    private var before: Map<Any, IntOffset>? = null // раскладка до смены данных, пока её не сравнили с новой
    private val settledMillis = HashMap<Any, Long>() // ключ строки → когда встала на место (uptime)

    // Данные списка сменились — прежняя раскладка ещё на месте: её сравнит с новой следующее измерение
    fun onData(data: Any, layout: () -> Map<Any, IntOffset>) {
        if (data === this.data) return
        this.data = data
        if (before == null) before = layout()
    }

    // Раскладка после смены данных: строки не на прежнем месте и новые встали на место в millis. Возвращает их число
    fun onLayout(millis: Long, layout: () -> Map<Any, IntOffset>): Int {
        val previous = before ?: return 0
        before = null
        settledMillis.values.removeAll { millis - it >= MOVE_GUARD_MILLIS }
        val current = layout()
        var count = 0
        for ((key, offset) in current) {
            if (previous[key] == offset) continue
            settledMillis[key] = millis
            count++
        }
        if (count > 0) log.d { "Строки встали на новые места: $count из ${current.size}, нажатия — через $MOVE_GUARD_MILLIS мс" }
        return count
    }

    // Нажатие в millis по строке key: встала на место меньше MOVE_GUARD_MILLIS назад (или уже после нажатия, пока оно
    // ждало обработки) — сколько мс назад, иначе null
    fun movedAgo(key: Any, millis: Long): Long? {
        val settled = settledMillis[key] ?: return null
        return (millis - settled).takeIf { it < MOVE_GUARD_MILLIS }
    }

    fun canPress(key: Any, millis: Long): Boolean {
        val ago = movedAgo(key, millis) ?: return true
        log.d {
            if (ago >= 0) {
                "Нажатие отброшено: строка встала на место $ago мс назад"
            } else {
                "Нажатие отброшено: строка встала на место через ${-ago} мс после него, пока нажатие ждало кадра"
            }
        }
        return false
    }
}

internal fun LazyGridLayoutInfo.itemOffsets(): Map<Any, IntOffset> = visibleItemsInfo.associate { it.key to it.offset }
