/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import me.zhanghai.android.files.BuildConfig

// Журнал одной области (тег): private val log = Logger("FileList"), затем log.d { "…" }. Строка — лямбдой. v — только
// debug: в release R8 вырезает вызов вместе со строкой, для частых мест (каждый кадр, каждая часть поиска). Остальное —
// Journal: debug пишет всё, release — в файл важное (I, W, E), D — только в память и на диск вокруг сбоя
class Logger(val tag: String) {
    inline fun v(message: () -> String) {
        if (BuildConfig.DEBUG) Journal.write(LogLevel.VERBOSE, tag, message(), null)
    }

    inline fun d(message: () -> String) {
        Journal.write(LogLevel.DEBUG, tag, message(), null)
    }

    inline fun i(message: () -> String) {
        Journal.write(LogLevel.INFO, tag, message(), null)
    }

    inline fun w(throwable: Throwable? = null, message: () -> String) {
        Journal.write(LogLevel.WARN, tag, message(), throwable)
    }

    inline fun e(throwable: Throwable? = null, message: () -> String) {
        Journal.write(LogLevel.ERROR, tag, message(), throwable)
    }
}
