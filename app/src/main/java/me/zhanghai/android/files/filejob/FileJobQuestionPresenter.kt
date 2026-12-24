/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.backgroundActivityStartNotificationTemplate
import me.zhanghai.android.files.app.notificationManager
import me.zhanghai.android.files.compat.getSystemServiceCompat
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.SeparateFileListActivity
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.util.SimpleActivityLifecycleCallbacks
import me.zhanghai.android.files.util.startActivitySafe

private val log = Logger("FileJob")

private const val LAUNCH_TIMEOUT_MILLIS = 3000L // Activity не открылась (система не дала) — уведомление
private const val RETURN_TIMEOUT_MILLIS = 500L // вернулись в окно с вопросом: он там сверху и сейчас покажется сам
private const val EXTERNAL_START_MILLIS = 2000L // операция извне: наш экран только что закрылся, а чужой ещё не занят

private val WINDOW_CLASS_NAMES = setOf(FileListActivity::class.java.name, SeparateFileListActivity::class.java.name)

// Где показать первый вопрос очереди (владелец, 2026-12-25): окно операции на экране — прозрачная Activity над ним; не
// видно или закрыто — над тем экраном mftlrs, который впереди; впереди чужое приложение — уведомление, а вернулись в
// mftlrs — Activity откроется сама. Ушли с вопроса в другое окно — в прежнем он закрывается. Всё — в главном потоке
internal object FileJobQuestionPresenter : SimpleActivityLifecycleCallbacks {
    private val handler = Handler(Looper.getMainLooper())
    private val updateRunnable = Runnable { update() }

    // Без Activity вопроса. Показывать — только над resumed: started без resumed — окно, из которого уходят (startActivity
    // вытянул бы его обратно вперёд), или под системным окном (разрешение, выбор приложения)
    private val startedActivities = mutableSetOf<Activity>()
    private val resumedActivities = mutableListOf<Activity>() // последняя — впереди
    private var lastActivityMillis: Long? = null

    private var questionActivity: FileJobQuestionActivity? = null
    private var isQuestionStarted = false
    private var launchDeadlineMillis = 0L
    private var returnDeadlineMillis = 0L
    private var windowDeadlineMillis = 0L // окно выходит вперёд по уведомлению: ещё раз не уведомлять

    private var notifiedQuestion: FileJobQuestion? = null

    fun initialize(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
        // Осталось от прежнего процесса: его выгрузили вместе с операцией, отвечать некому
        notificationManager.cancel(NotificationIds.FILE_JOB_QUESTION)
        MainScope().launch { fileJobQuestions.questions.collect { update() } }
    }

    fun onQuestionActivityOpened(activity: FileJobQuestionActivity) {
        launchDeadlineMillis = 0
        questionActivity?.takeIf { it !== activity }?.finish()
        questionActivity = activity
    }

    // Следующий вопрос — в той же Activity, если окно его операции не на экране в другом месте
    fun isPlaceFor(question: FileJobQuestion, activity: Activity): Boolean =
        question.windowTaskId == activity.taskId ||
            resumedActivities.none { !it.isFinishing && it.taskId == question.windowTaskId }

    // Нажали уведомление: окно операции (закрыто — другое окно mftlrs) — вперёд, вопрос откроется над ним сам. false —
    // окон нет или операция начата извне: вопрос — прямо над тем, что на экране
    fun openWindowFromNotification(): Boolean {
        notifiedQuestion = null
        val windowTaskId = fileJobQuestions.questions.value.firstOrNull()?.windowTaskId ?: return false
        val tasks = application.getSystemServiceCompat(ActivityManager::class.java).appTasks
            .mapNotNull { task -> task.taskInfo?.takeIf { it.numActivities > 0 }?.let { it to task } }
        val (taskInfo, task) = tasks.find { (info, _) -> info.taskId == windowTaskId }
            ?: tasks.find { (info, _) -> info.baseActivity?.className in WINDOW_CLASS_NAMES }
            ?: return false
        log.d { "Вопрос операции: окно ${taskInfo.taskId} — вперёд" }
        windowDeadlineMillis = SystemClock.uptimeMillis() + LAUNCH_TIMEOUT_MILLIS
        handler.postDelayed({ update() }, LAUNCH_TIMEOUT_MILLIS)
        task.moveToFront()
        return true
    }

    override fun onActivityStarted(activity: Activity) {
        if (activity !is FileJobQuestionActivity) {
            startedActivities += activity
        } else if (activity === questionActivity) {
            isQuestionStarted = true
        }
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
        if (activity === questionActivity && !activity.isChangingConfigurations) isQuestionStarted = false
        onActivityChanged()
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (activity === questionActivity) {
            questionActivity = null
            isQuestionStarted = false
        }
        onActivityChanged()
    }

    // Не сразу: при повороте и смене экрана вызовы идут подряд
    private fun onActivityChanged() {
        lastActivityMillis = SystemClock.uptimeMillis()
        handler.removeCallbacks(updateRunnable)
        handler.post(updateRunnable)
    }

    private fun update() {
        val question = fileJobQuestions.questions.value.firstOrNull()
        val activity = questionActivity?.takeIf { !it.isFinishing }
        // Вопросов нет — Activity закроется сама; она на экране — сама возьмёт следующий
        if (question == null || (activity != null && isQuestionStarted)) {
            returnDeadlineMillis = 0
            cancelNotification()
            return
        }
        val nowMillis = SystemClock.uptimeMillis()
        if (nowMillis < launchDeadlineMillis) return

        // Рядом на экране несколько окон (split screen, DeX): впереди — то, что в фокусе
        val resumed = resumedActivities.filter { !it.isFinishing }.sortedBy { it.hasWindowFocus() }
        val host = questionHost(resumed, question.windowTaskId) { it.taskId }
        if (host == null) {
            returnDeadlineMillis = 0
            if (nowMillis < windowDeadlineMillis || startedActivities.any { !it.isFinishing }) return
            val isJustStartedOutside = question.windowTaskId == null && activity == null && !question.isSeen &&
                lastActivityMillis.let { it != null && nowMillis - it < EXTERNAL_START_MILLIS }
            if (isJustStartedOutside) launch(application, question, nowMillis) else notify(question)
            return
        }
        if (activity != null && activity.taskId == host.taskId) {
            if (returnDeadlineMillis == 0L) {
                returnDeadlineMillis = nowMillis + RETURN_TIMEOUT_MILLIS
                handler.postDelayed({ update() }, RETURN_TIMEOUT_MILLIS)
            }
            if (nowMillis < returnDeadlineMillis) return
        }
        returnDeadlineMillis = 0
        activity?.finish()
        launch(host, question, nowMillis)
    }

    private fun launch(context: Context, question: FileJobQuestion, nowMillis: Long) {
        log.d {
            val place = (context as? Activity)?.let { "над ${it.javaClass.simpleName}, задача ${it.taskId}" }
            "Вопрос операции ${question.page.javaClass.simpleName} (окно ${question.windowTaskId}): " +
                (place ?: "своей задачей")
        }
        launchDeadlineMillis = nowMillis + LAUNCH_TIMEOUT_MILLIS
        handler.postDelayed({ update() }, LAUNCH_TIMEOUT_MILLIS)
        val intent = Intent(context, FileJobQuestionActivity::class.java)
        // Без NEW_TASK — в задаче экрана, над которым открываем: то же окно и размер (DeX, split screen)
        intent.addFlags(if (context is Activity) Intent.FLAG_ACTIVITY_SINGLE_TOP else Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivitySafe(intent)
        cancelNotification()
    }

    // Нет разрешения на уведомления — не покажется, вопрос откроется при возврате в mftlrs
    @SuppressLint("MissingPermission")
    private fun notify(question: FileJobQuestion) {
        if (notifiedQuestion === question) return
        log.d { "Вопрос операции ${question.page.javaClass.simpleName}: уведомление" }
        val pendingIntent = PendingIntent.getActivity(
            application, NotificationIds.FILE_JOB_QUESTION,
            FileJobQuestionActivity.createNotificationIntent(application),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = backgroundActivityStartNotificationTemplate.createBuilder(application)
            .setContentTitle(question.notificationTitle)
            .setContentText(question.notificationText)
            .setContentIntent(pendingIntent)
            .setSilent(question.isSeen)
            .build()
        notificationManager.notify(NotificationIds.FILE_JOB_QUESTION, notification)
        notifiedQuestion = question
    }

    private fun cancelNotification() {
        if (notifiedQuestion == null) return
        notificationManager.cancel(NotificationIds.FILE_JOB_QUESTION)
        notifiedQuestion = null
    }
}
