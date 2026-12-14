/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.os.StrictMode
import android.os.strictmode.Violation
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

internal const val STRICT_MODE_TAG = "StrictMode"

private val log = Logger(STRICT_MODE_TAG)

private val SYSTEM_PACKAGES = listOf(
    "android.", "androidx.", "java.", "javax.", "kotlin.", "kotlinx.", "dalvik.", "libcore.", "com.android.", "sun.",
)

// Только debug: нарушения StrictMode — диск и сеть в главном потоке, незакрытые ресурсы, утечки Activity — в журнал, а не
// в падение. Одно место — одна запись W со стеком (первая); повторы — числом при уходе приложения в фон (logRepeats).
// Политика главного потока строится от текущей: сеть в главном потоке по-прежнему падает, как в release
internal object StrictModeJournal {
    private val part = JournalPart("StrictMode")
    private val counts = ConcurrentHashMap<String, Int>()

    fun enable() {
        part.guard { setPolicies() }
    }

    // Сколько раз повторилось каждое нарушение с запуска процесса
    fun logRepeats() {
        part.guard {
            val repeats = counts.entries.filter { it.value > 1 }.sortedByDescending { it.value }
            if (repeats.isEmpty()) return
            log.d { "Повторы нарушений: " + repeats.joinToString("; ") { "${it.key} ×${it.value}" } }
        }
    }

    private fun setPolicies() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "mftlrs-strictmode").apply { isDaemon = true } }
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy())
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .detectResourceMismatches()
                .detectUnbufferedIo()
                .penaltyListener(executor) { part.guard { onViolation(it) } }
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder(StrictMode.getVmPolicy())
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectLeakedSqlLiteObjects()
                .detectActivityLeaks()
                .detectFileUriExposure()
                .detectContentUriWithoutPermission()
                .penaltyListener(executor) { part.guard { onViolation(it) } }
                .build()
        )
    }

    // Место — первый кадр стека из кода приложения: там и править, даже если читает библиотека. Кода приложения в стеке
    // нет (прошивка в Choreographer, инструменты проверки) — только счёт, D: не наше
    private fun onViolation(violation: Violation) {
        val stack = violation.stackTrace
        val appFrame = stack.firstOrNull { it.className.startsWith(APP_PACKAGE) && !it.className.startsWith(LOG_PACKAGE) }
        val frame = appFrame ?: stack.firstOrNull { frame -> SYSTEM_PACKAGES.none { frame.className.startsWith(it) } }
            ?: stack.firstOrNull()
        val place = frame?.let { "${it.className}.${it.methodName}" } ?: "?"
        val key = "${violation.javaClass.simpleName} в $place"
        val count = counts.merge(key, 1, Int::plus) ?: 1
        if (count > 1) return
        if (appFrame != null) log.w(violation) { "Нарушение: $key" } else log.d { "Нарушение вне кода приложения: $key" }
    }
}

private const val APP_PACKAGE = "me.zhanghai.android.files."
private const val LOG_PACKAGE = "me.zhanghai.android.files.log."
