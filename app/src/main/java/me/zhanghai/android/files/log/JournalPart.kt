/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

// Часть журнала (поток записи, сторож, кадры, StrictMode…): любая её ошибка не роняет приложение — строка в logcat, после
// maxFailures ошибок часть выключается до перезапуска процесса. Всё, что журнал делает сам, — внутри guard
internal class JournalPart(private val name: String, private val maxFailures: Int = 1) {
    @Volatile
    var isFailed = false
        private set

    @Volatile
    private var failures = 0

    inline fun guard(block: () -> Unit) {
        if (isFailed) return
        try {
            block()
        } catch (e: Throwable) {
            fail(e)
        }
    }

    fun fail(throwable: Throwable) {
        failures++
        if (failures >= maxFailures) isFailed = true
        val state = if (isFailed) "выключена" else "ошибка $failures из $maxFailures"
        Journal.reportFailure("часть «$name» — $state", throwable)
    }
}
