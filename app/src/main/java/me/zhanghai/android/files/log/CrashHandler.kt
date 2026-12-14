/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

private val log = Logger("Crash")

// Необработанное исключение любого потока (и корутин): в журнал вместе с последними событиями и сразу на диск, дальше —
// прежний обработчик (окно системы, процесс завершается)
internal fun installCrashHandler() {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            log.e(throwable) { "Падение в потоке ${thread.name}" }
            Journal.flush()
        }
        previous?.uncaughtException(thread, throwable)
    }
}
