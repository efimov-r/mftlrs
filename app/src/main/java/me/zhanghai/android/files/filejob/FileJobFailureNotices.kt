/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.backgroundActivityStartNotificationTemplate
import me.zhanghai.android.files.app.notificationManager
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.log.Logger

private val log = Logger("FileJob")

private const val SHOW_WAIT_MILLIS = 2000L // с запасом на долгий кадр главного экрана: иначе уведомление мелькнёт зря
private const val NOTIFICATION_TAG = "file_job_failure" // id операции занят её уведомлением о прогрессе

internal val fileJobFailureNotices = FileJobFailureNotices(
    showWaitMillis = SHOW_WAIT_MILLIS,
    notify = ::notifyFailure,
    cancel = ::cancelFailureNotification,
)

// title — что не удалось, text — почему
internal data class FileJobFailure(val id: Int, val title: String, val text: String)

// Итоговая ошибка операции, строку которой островок не показал, — уведомлением (владелец, 2026-12-25). Виден ли экран,
// не угадываем (onStop опаздывает): показана — значит, строка нарисована; отметка не пришла — уведомление. Нарисовали
// позже, при возврате, — снимается. Выгрузили процесс — островок пуст, отмечать нечего, уведомление остаётся
internal class FileJobFailureNotices(
    private val showWaitMillis: Long,
    private val notify: (FileJobFailure) -> Unit,
    private val cancel: (id: Int) -> Unit,
) {
    private val shownIds = MutableStateFlow<Set<Int>>(emptySet())
    private val notifiedIds = mutableSetOf<Int>()

    // Ждёт поток самой операции: пока она не кончилась, сервис держит процесс и не даёт телефону уснуть. Прервали
    // ожидание — операцию отменили (о ней знают) или остановлен сервис (уведомить сразу)
    fun report(failure: FileJobFailure, isCanceled: () -> Boolean) {
        val isKnown = try {
            runBlocking { withTimeoutOrNull(showWaitMillis) { shownIds.first { failure.id in it } } } != null
        } catch (e: InterruptedException) {
            isCanceled()
        }
        if (isKnown) return

        synchronized(notifiedIds) {
            if (failure.id in shownIds.value) return
            notify(failure)
            notifiedIds += failure.id
        }
    }

    // Строка ошибки нарисована на островке
    fun onShown(id: Int) {
        if (id in shownIds.value) return

        shownIds.update { it + id }
        synchronized(notifiedIds) {
            if (notifiedIds.remove(id)) cancel(id)
        }
    }
}

// Нет разрешения на уведомления — не покажется, ошибка ждёт на островке
@SuppressLint("MissingPermission")
private fun notifyFailure(failure: FileJobFailure) {
    log.d { "Ошибка операции ${failure.id}: на островке не показана, уведомление" }
    val notification = backgroundActivityStartNotificationTemplate.createBuilder(application)
        .setContentTitle(failure.title)
        .setContentText(failure.text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(failure.text))
        .setContentIntent(createIslandPendingIntent())
        .setOngoing(false) // решать нечего — можно смахнуть
        .build()
    notificationManager.notify(NOTIFICATION_TAG, failure.id, notification)
}

// Показать островок. Как тап по значку в лаунчере: главное окно — вперёд, каким было. Островок у всех окон общий
internal fun createIslandPendingIntent(): PendingIntent {
    val intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setClass(application, FileListActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    return PendingIntent.getActivity(
        application, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun cancelFailureNotification(id: Int) {
    log.d { "Ошибка операции $id: показана на островке, уведомление снято" }
    notificationManager.cancel(NOTIFICATION_TAG, id)
}
