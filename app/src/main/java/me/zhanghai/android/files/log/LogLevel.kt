/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.util.Log

// Уровни журнала; куда идёт строка каждого уровня в debug и release — Journal
enum class LogLevel(val letter: Char, val priority: Int) {
    VERBOSE('V', Log.VERBOSE),
    DEBUG('D', Log.DEBUG),
    INFO('I', Log.INFO),
    WARN('W', Log.WARN),
    ERROR('E', Log.ERROR),
}
