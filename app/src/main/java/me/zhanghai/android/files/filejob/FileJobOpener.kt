/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.backgroundActivityStartNotificationTemplate
import me.zhanghai.android.files.app.notificationManager
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.util.SimpleActivityLifecycleCallbacks
import me.zhanghai.android.files.util.startActivitySafe

private val log = Logger("FileJob")

private const val OUTSIDE_START_MILLIS = 2000L // ярлык файла: наш экран только что закрылся, а чужой ещё не занят
private const val NOTIFICATION_TAG = "file_job_open" // id операции занят её уведомлением о прогрессе

// Распакованный файл из архива: intent открывает его, заголовок и текст — уведомлению
internal class FileJobOpening(
    val jobId: Int,
    val windowTaskId: Int?, // окно, где нажали на файл; null — открыт ярлыком
    val intent: Intent,
    val notificationTitle: String,
    val notificationText: String,
)

internal enum class FileJobOpeningPlace {
    WINDOW, // свой экран впереди
    LATER, // свой экран виден, но не впереди: закрыт вопросом или окном выбора либо уходит (onStop опаздывает)
    OUTSIDE, // своих экранов нет, но файл открыт ярлыком только что
    NOTIFICATION, // впереди чужое приложение
}

// Откуда открыть распакованный файл. Открывать — только из экрана, который впереди: запуск из фона Android молча не
// даст, файл потерялся бы. Из окна, где нажали на файл, — с затемнением, как обычный файл (openInOtherWindow); из другого
// экрана mftlrs — поверх него; ушли из mftlrs — уведомление. Всё — в главном потоке
internal object FileJobOpener : SimpleActivityLifecycleCallbacks {
    private val handler = Handler(Looper.getMainLooper())
    private val updateRunnable = Runnable { update() }

    private val startedActivities = mutableSetOf<Activity>()
    private val resumedActivities = mutableListOf<Activity>() // без окна вопроса: оно уходит; последняя — впереди
    private var lastActivityMillis: Long? = null

    private val openings = mutableListOf<FileJobOpening>()

    fun initialize(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    // Из потока операции
    fun open(opening: FileJobOpening) {
        handler.post {
            openings += opening
            update()
        }
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivities += activity
        onActivityChanged()
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity !is FileJobQuestionActivity) resumedActivities += activity
        onActivityChanged()
    }

    override fun onActivityPaused(activity: Activity) {
        resumedActivities -= activity
        onActivityChanged()
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities -= activity
        onActivityChanged()
    }

    override fun onActivityDestroyed(activity: Activity) = onActivityChanged()

    // Не сразу: при повороте и смене экрана вызовы идут подряд
    private fun onActivityChanged() {
        lastActivityMillis = SystemClock.uptimeMillis()
        handler.removeCallbacks(updateRunnable)
        if (openings.isNotEmpty()) handler.post(updateRunnable)
    }

    private fun update() {
        // Рядом на экране несколько окон (split screen, DeX): впереди — то, что в фокусе
        val resumed = resumedActivities.filter { !it.isFinishing }.sortedBy { it.hasWindowFocus() }
        val sinceActivityMillis = lastActivityMillis?.let { SystemClock.uptimeMillis() - it }

        for (opening in openings.toList()) {
            val place = openingPlace(
                isResumed = resumed.isNotEmpty(),
                isStarted = startedActivities.any { !it.isFinishing },
                isFromWindow = opening.windowTaskId != null,
                sinceActivityMillis = sinceActivityMillis,
            )
            log.d { "Файл из архива готов (окно ${opening.windowTaskId}): $place" }
            when (place) {
                FileJobOpeningPlace.WINDOW ->
                    openFrom(questionHost(resumed, opening.windowTaskId) { it.taskId }!!, opening.intent)
                FileJobOpeningPlace.LATER -> continue
                FileJobOpeningPlace.OUTSIDE ->
                    application.startActivitySafe(opening.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                FileJobOpeningPlace.NOTIFICATION -> notify(opening)
            }
            openings -= opening
        }
    }

    private fun openFrom(host: Activity, intent: Intent) {
        if (host is FileListActivity) host.openInOtherWindow(intent) else host.startActivitySafe(intent)
    }

    // Нет разрешения на уведомления — не покажется
    @SuppressLint("MissingPermission")
    private fun notify(opening: FileJobOpening) {
        val pendingIntent = PendingIntent.getActivity(
            application, opening.jobId, opening.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = backgroundActivityStartNotificationTemplate.createBuilder(application)
            .setContentTitle(opening.notificationTitle)
            .setContentText(opening.notificationText)
            .setContentIntent(pendingIntent)
            .build()
        notificationManager.notify(NOTIFICATION_TAG, opening.jobId, notification)
    }
}

internal fun openingPlace(
    isResumed: Boolean,
    isStarted: Boolean,
    isFromWindow: Boolean,
    sinceActivityMillis: Long?, // после последней смены своих экранов; null — их не было
): FileJobOpeningPlace =
    when {
        isResumed -> FileJobOpeningPlace.WINDOW
        isStarted -> FileJobOpeningPlace.LATER
        !isFromWindow && sinceActivityMillis != null && sinceActivityMillis < OUTSIDE_START_MILLIS ->
            FileJobOpeningPlace.OUTSIDE
        else -> FileJobOpeningPlace.NOTIFICATION
    }
