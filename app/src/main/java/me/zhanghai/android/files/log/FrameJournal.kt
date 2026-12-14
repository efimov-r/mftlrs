/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import java.util.Locale
import kotlin.math.max

internal const val FRAMES_TAG = "Frames"

private val log = Logger(FRAMES_TAG)
private val part = JournalPart("кадры")

private const val NANOS_PER_MILLI = 1_000_000L

// Кадры каждого окна приложения — только debug (Journal): FrameMetrics, пока Activity на экране, разбор — в своём потоке.
// Замёрзший кадр (от FROZEN_MILLIS, как у Android vitals) — W с разбивкой по фазам и тем, после чего; долгий (от
// SLOW_MILLIS) — D; каждый кадр дольше двух сроков — V. Итог за время на экране — при уходе: I, если были долгие, иначе D
internal object FrameJournal : Application.ActivityLifecycleCallbacks {
    const val SLOW_MILLIS = 100L
    const val FROZEN_MILLIS = 700L

    private val handler by lazy { Handler(HandlerThread("mftlrs-frames").apply { start() }.looper) }
    private val listeners = HashMap<Activity, FrameListener>() // только в главном потоке

    fun register(application: Application) {
        part.guard { application.registerActivityLifecycleCallbacks(this) }
    }

    override fun onActivityResumed(activity: Activity) {
        part.guard {
            if (activity in listeners) return
            val refreshRate = runCatching { activity.display?.refreshRate }.getOrNull() ?: 60f
            val listener = FrameListener(activity.javaClass.simpleName, refreshRate)
            activity.window.addOnFrameMetricsAvailableListener(listener, handler)
            listeners[activity] = listener
        }
    }

    override fun onActivityPaused(activity: Activity) {
        part.guard {
            val listener = listeners.remove(activity) ?: return
            activity.window.removeOnFrameMetricsAvailableListener(listener)
            handler.post { part.guard { listener.logSummary() } } // после кадров, что ещё в очереди потока
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

    override fun onActivityStarted(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {}

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(activity: Activity) {}
}

private class FrameListener(val screen: String, refreshRate: Float) : Window.OnFrameMetricsAvailableListener {
    private val intervalNanos = (1_000_000_000 / refreshRate).toLong()

    private var frames = 0
    private var jankyFrames = 0 // не успел к сроку
    private var slowFrames = 0
    private var frozenFrames = 0
    private var lostReports = 0 // замеры, которые система не успела отдать
    private var worstMillis = 0L
    private var firstFrameMillis: Long? = null

    override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropCountSinceLastInvocation: Int) {
        part.guard { onFrame(metrics, dropCountSinceLastInvocation) }
    }

    private fun onFrame(metrics: FrameMetrics, dropCountSinceLastInvocation: Int) {
        lostReports += dropCountSinceLastInvocation
        val totalNanos = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val millis = totalNanos / NANOS_PER_MILLI
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) {
            firstFrameMillis = millis
            log.d { "Первый кадр $screen: ${describe(metrics)}" }
            return
        }

        frames++
        val deadlineNanos = deadlineNanos(metrics)
        if (totalNanos > deadlineNanos) jankyFrames++
        worstMillis = max(worstMillis, millis)
        when {
            millis >= FrameJournal.FROZEN_MILLIS -> {
                frozenFrames++
                slowFrames++
                log.w { "Замёрзший кадр $screen: ${describe(metrics)}" }
            }
            millis >= FrameJournal.SLOW_MILLIS -> {
                slowFrames++
                log.d { "Долгий кадр $screen: ${describe(metrics)}" }
            }
            totalNanos > deadlineNanos * 2 -> log.v { "Кадр $screen: ${describe(metrics)}" }
        }
    }

    // Срок кадра (Android 12+), иначе интервал экрана
    private fun deadlineNanos(metrics: FrameMetrics): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val deadline = metrics.getMetric(FrameMetrics.DEADLINE)
            if (deadline > 0) return deadline
        }
        return intervalNanos
    }

    // Время — с намеченного vsync (u — тот же отсчёт, что у строк журнала); фазы в мс. Compose: композиция — в
    // «анимации», раскладка и строки ленивых списков — в «измерении», запись отрисовки — в «отрисовке»
    private fun describe(metrics: FrameMetrics): String {
        fun ms(metric: Int): Long = metrics.getMetric(metric) / NANOS_PER_MILLI

        val vsync = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) / NANOS_PER_MILLI
        val gpu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ", GPU ${ms(FrameMetrics.GPU_DURATION)}" else ""
        return "${ms(FrameMetrics.TOTAL_DURATION)} мс, vsync u$vsync: задержка ${ms(FrameMetrics.UNKNOWN_DELAY_DURATION)}, " +
            "ввод ${ms(FrameMetrics.INPUT_HANDLING_DURATION)}, анимация и композиция ${ms(FrameMetrics.ANIMATION_DURATION)}, " +
            "измерение ${ms(FrameMetrics.LAYOUT_MEASURE_DURATION)}, отрисовка ${ms(FrameMetrics.DRAW_DURATION)}, " +
            "синхронизация ${ms(FrameMetrics.SYNC_DURATION)}, команды ${ms(FrameMetrics.COMMAND_ISSUE_DURATION)}, " +
            "буферы ${ms(FrameMetrics.SWAP_BUFFERS_DURATION)}$gpu" +
            Journal.lastEvent?.let { "; после «$it»" }.orEmpty()
    }

    // В потоке замеров, после последнего кадра
    fun logSummary() {
        if (frames == 0 && firstFrameMillis == null) return
        val message = {
            val jankyPercent = if (frames > 0) jankyFrames * 100.0 / frames else 0.0
            String.format(
                Locale.ROOT,
                "Кадры %s за время на экране: %d, не успели к сроку %.1f %%, от %d мс — %d, от %d мс — %d, худший %d мс",
                screen, frames, jankyPercent, FrameJournal.SLOW_MILLIS, slowFrames, FrameJournal.FROZEN_MILLIS,
                frozenFrames, worstMillis,
            ) + firstFrameMillis?.let { ", первый кадр $it мс" }.orEmpty() +
                (if (lostReports > 0) ", замеров потеряно $lostReports" else "")
        }
        if (slowFrames > 0) log.i(message) else log.d(message = message)
    }
}
