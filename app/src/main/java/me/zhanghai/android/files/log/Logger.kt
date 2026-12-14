/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import me.zhanghai.android.files.BuildConfig

// Журнал одной области (тег): private val log = Logger("FileList"), затем log.d { "…" }. Строка — лямбдой.
// v и d — только debug: в release R8 вырезает вызов вместе со строкой — ни вычисления, ни памяти (v — для частых мест:
// каждый кадр, каждая часть поиска). i, w, e — и в release: в файл (Journal). Ошибка при сборке строки не уходит
// вызывающему — только в logcat
class Logger(val tag: String) {
    inline fun v(throwable: Throwable? = null, message: () -> String) {
        if (BuildConfig.DEBUG) write(LogLevel.VERBOSE, throwable, message)
    }

    inline fun d(throwable: Throwable? = null, message: () -> String) {
        if (BuildConfig.DEBUG) write(LogLevel.DEBUG, throwable, message)
    }

    inline fun i(message: () -> String) {
        write(LogLevel.INFO, null, message)
    }

    inline fun w(throwable: Throwable? = null, message: () -> String) {
        write(LogLevel.WARN, throwable, message)
    }

    inline fun e(throwable: Throwable? = null, message: () -> String) {
        write(LogLevel.ERROR, throwable, message)
    }

    @PublishedApi
    internal inline fun write(level: LogLevel, throwable: Throwable?, message: () -> String) {
        val text = try {
            message()
        } catch (e: Throwable) {
            Journal.reportFailure("строка $tag не собрана", e)
            return
        }
        Journal.write(level, tag, text, throwable)
    }
}
