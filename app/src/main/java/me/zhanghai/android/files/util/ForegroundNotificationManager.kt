/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2027.
 */

package me.zhanghai.android.files.util

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import androidx.core.app.ServiceCompat
import me.zhanghai.android.files.app.notificationManager
import me.zhanghai.android.files.compat.stopForegroundCompat
import me.zhanghai.android.files.log.Logger

private val log = Logger("FileJob")

class ForegroundNotificationManager(private val service: Service) {
    private val notifications = mutableMapOf<Int, Notification>()

    private var foregroundId = 0

    private var isDenied = false

    @SuppressLint("MissingPermission")
    fun notify(id: Int, notification: Notification) {
        synchronized(notifications) {
            if ((foregroundId == 0 || id == foregroundId) && startForeground(id, notification)) {
                foregroundId = id
            } else {
                notificationManager.notify(id, notification)
            }
            notifications[id] = notification
        }
    }

    // false — Android не дал: mftlrs в фоне (ForegroundServiceStartNotAllowedException, с Android 12). Уведомление тогда
    // обычное, а следующее пробует снова
    private fun startForeground(id: Int, notification: Notification): Boolean =
        try {
            service.startForeground(id, notification)
            isDenied = false
            true
        } catch (e: IllegalStateException) {
            if (!isDenied) log.w(e) { "Сервис операций — в фоне: Android может остановить его" }
            isDenied = true
            false
        }

    fun cancel(id: Int) {
        synchronized(notifications) {
            if (id !in notifications) {
                return
            }
            if (id == foregroundId) {
                if (notifications.size == 1) {
                    service.stopForegroundCompat(ServiceCompat.STOP_FOREGROUND_REMOVE)
                    notifications -= id
                    foregroundId = 0
                } else {
                    notifications.entries.find { it.key != id }!!.let {
                        service.startForeground(it.key, it.value)
                        foregroundId = it.key
                    }
                    notificationManager.cancel(id)
                    notifications -= id
                }
            } else {
                notificationManager.cancel(id)
                notifications -= id
            }
        }
    }
}
