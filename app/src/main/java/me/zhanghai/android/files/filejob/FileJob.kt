/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.app.Notification
import me.zhanghai.android.files.util.showToast
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

abstract class FileJob {
    val id = Random().nextInt()

    internal lateinit var service: FileJobService
        private set

    // Guards posting the notification against the job having finished, as the ticker posts from its own thread.
    private val notificationLock = Any()
    private var isFinished = false
    @Volatile
    private var progressTick: (() -> Unit)? = null
    private var progressTicker: ScheduledFuture<*>? = null

    fun runOn(service: FileJobService) {
        this.service = service
        try {
            run()
            // TODO: Toast
        } catch (e: InterruptedIOException) {
            // TODO
            e.printStackTrace()
        } catch (e: Exception) {
            e.printStackTrace()
            service.showToast(e.toString())
        } finally {
            synchronized(notificationLock) {
                isFinished = true
                progressTicker?.cancel(false)
            }
            service.notificationManager.cancel(id)
        }
    }

    @Throws(IOException::class)
    protected abstract fun run()

    internal fun showNotification(notification: Notification) {
        synchronized(notificationLock) {
            if (!isFinished) {
                service.notificationManager.notify(id, notification)
            }
        }
    }

    /**
     * Runs [tick] every second until the job finishes, replacing the previous one: progress is posted when data comes,
     * so without it the notification would freeze when the transfer stalls.
     */
    internal fun setProgressTick(tick: () -> Unit) {
        progressTick = tick
        synchronized(notificationLock) {
            if (progressTicker == null && !isFinished) {
                progressTicker = progressTickExecutor.scheduleWithFixedDelay(
                    {
                        try {
                            progressTick?.invoke()
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }, PROGRESS_TICK_MILLIS, PROGRESS_TICK_MILLIS, TimeUnit.MILLISECONDS
                )
            }
        }
    }

    companion object {
        private const val PROGRESS_TICK_MILLIS = 1000L

        private val progressTickExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "FileJob.ProgressTick").apply { isDaemon = true }
        }
    }
}
