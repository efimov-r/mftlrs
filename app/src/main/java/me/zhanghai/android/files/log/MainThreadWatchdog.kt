/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

internal const val MAIN_THREAD_TAG = "MainThread"

private val log = Logger(MAIN_THREAD_TAG)
private val part = JournalPart("сторож главного потока")

// Сторож главного потока — только debug (в release выключен: владелец, 2026-12-14; включает Journal), пока приложение на
// экране: фоновый поток каждые PERIOD_MILLIS ставит в очередь главного отметку. Не выполнилась за порог — поток занят:
// снимаются его стеки, пока не освободится; потом одна запись — сколько не отвечал, после чего и где стоял (одинаковые
// стеки — один раз с числом). Дольше ANR_WARNING_MILLIS — запись сразу, не дожидаясь: система может завершить процесс
// по ANR
internal object MainThreadWatchdog {
    private const val PERIOD_MILLIS = 100L
    private const val CHECK_MILLIS = 50L
    private const val THRESHOLD_MILLIS = 200L
    private const val WARNING_MILLIS = 500L // от него — W, короче — D
    private const val SAMPLE_MILLIS = 250L
    private const val MAX_SAMPLES = 8
    private const val ANR_WARNING_MILLIS = 4000L
    private const val STACK_DEPTH = 25

    private val lock = ReentrantLock()
    private val foregroundChanged = lock.newCondition()
    private var isForeground = false
    private var isStarted = false

    // Из главного потока, по жизненному циклу процесса (Journal)
    fun setForeground(foreground: Boolean) {
        part.guard {
            lock.withLock {
                isForeground = foreground
                if (foreground && !isStarted) {
                    isStarted = true
                    thread(name = "mftlrs-watchdog", isDaemon = true) { part.guard { loop() } }
                }
                foregroundChanged.signalAll()
            }
        }
    }

    private class Tick : Runnable {
        val postedMillis = SystemClock.uptimeMillis()

        @Volatile
        var answeredMillis = 0L

        override fun run() {
            answeredMillis = SystemClock.uptimeMillis()
        }
    }

    private fun loop() {
        val handler = Handler(Looper.getMainLooper())
        while (!part.isFailed) {
            lock.withLock {
                while (!isForeground) foregroundChanged.await()
            }
            val tick = Tick()
            handler.post(tick)
            Thread.sleep(PERIOD_MILLIS)
            if (tick.answeredMillis == 0L) watch(tick)
        }
    }

    private fun watch(tick: Tick) {
        val mainThread = Looper.getMainLooper().thread
        val stacks = LinkedHashMap<String, Int>() // стек → сколько раз снят
        var sampleCount = 0
        var context: String? = null
        var nextSampleMillis = tick.postedMillis + THRESHOLD_MILLIS
        var isAnrWarned = false
        while (tick.answeredMillis == 0L) {
            val now = SystemClock.uptimeMillis()
            if (now >= nextSampleMillis && sampleCount < MAX_SAMPLES) {
                if (context == null) context = Journal.lastEvent
                val stack = formatStack(mainThread.stackTrace)
                stacks[stack] = (stacks[stack] ?: 0) + 1
                sampleCount++
                nextSampleMillis = now + SAMPLE_MILLIS
            }
            if (!isAnrWarned && now - tick.postedMillis >= ANR_WARNING_MILLIS) {
                isAnrWarned = true
                log.w { "Главный поток не отвечает уже ${now - tick.postedMillis} мс${after(context)}${format(stacks)}" }
                Journal.flush()
            }
            Thread.sleep(CHECK_MILLIS)
        }

        val millis = tick.answeredMillis - tick.postedMillis
        if (millis < THRESHOLD_MILLIS) return
        val message = { "Главный поток не отвечал $millis мс${after(context)}${format(stacks)}" }
        if (millis >= WARNING_MILLIS) log.w(message = message) else log.d(message = message)
    }

    private fun after(context: String?): String = context?.let { ", после «$it»" }.orEmpty()

    private fun formatStack(stack: Array<StackTraceElement>): String =
        stack.take(STACK_DEPTH).joinToString("\n") { "\tat $it" }

    private fun format(stacks: Map<String, Int>): String {
        if (stacks.isEmpty()) return "; стек не снят"
        return stacks.entries.joinToString("") { (stack, count) -> "\nстек ×$count:\n$stack" }
    }
}
