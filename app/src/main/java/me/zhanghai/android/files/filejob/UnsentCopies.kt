/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.backgroundActivityStartNotificationTemplate
import me.zhanghai.android.files.app.notificationManager
import me.zhanghai.android.files.file.isRemotePath
import me.zhanghai.android.files.file.name
import java.net.URI

private const val NOTIFICATION_TAG = "unsent_copy"

// Копии, которые на место файла не попали и ждут ответа (UploadCopies): отправку остановили, процесс выгрузили, на
// телефоне не хватило места. У каждой — строка на островке и уведомление: «Отправить ещё раз» (в закрытую папку —
// «Повторить») и «Удалить копию»
internal object UnsentCopies {
    private val shownIds = mutableSetOf<Int>()

    // isSilent — без звука и всплывания: человек сам остановил отправку
    @Synchronized
    fun update(copies: List<UploadCopy>, isSilent: Boolean) {
        val ids = copies.mapTo(mutableSetOf()) { it.id }
        (shownIds - ids).forEach { hide(it) }
        copies.filter { it.id !in shownIds }.forEach { show(it, isSilent) }
        shownIds.clear()
        shownIds += ids
    }

    private fun show(copy: UploadCopy, isSilent: Boolean) {
        val file = Paths.get(URI.create(copy.target))
        val isOnServer = file.isRemotePath
        val titleRes = if (isOnServer) R.string.unsent_copy_title_format else R.string.file_job_failed_save_format
        val title = application.getString(titleRes, file.name)
        FileJobProgresses.keep(
            FileJobProgress(
                id = copy.id,
                title = title,
                fraction = 0f,
                text = application.getString(R.string.unsent_copy_kept),
                result = FileJobResult.Unsent(file.name, copy.isIncomplete, isOnServer),
            )
        )
        val textRes = if (copy.isIncomplete) R.string.unsent_copy_no_space_text else R.string.unsent_copy_text
        val sendTextRes = if (isOnServer) R.string.unsent_copy_send else R.string.retry
        notify(copy.id, title, application.getString(textRes), application.getString(sendTextRes), isSilent)
    }

    private fun hide(id: Int) {
        FileJobProgresses.remove(id)
        notificationManager.cancel(NOTIFICATION_TAG, id)
    }

    // Нет разрешения на уведомления — не покажется, копия ждёт на островке
    @SuppressLint("MissingPermission")
    private fun notify(id: Int, title: String, text: String, sendText: String, isSilent: Boolean) {
        val notification = backgroundActivityStartNotificationTemplate.createBuilder(application)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(createIslandPendingIntent())
            .addAction(0, sendText, FileJobReceiver.createSendCopyIntent(id).toPending(id))
            .addAction(
                0, application.getString(R.string.unsent_copy_delete),
                FileJobReceiver.createDeleteCopyIntent(id).toPending(id),
            )
            .setOngoing(false) // смахнули — копия ждёт на островке
            .setAutoCancel(false)
            .setSilent(isSilent)
            .build()
        notificationManager.notify(NOTIFICATION_TAG, id, notification)
    }

    private fun Intent.toPending(id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            application, id, this, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
