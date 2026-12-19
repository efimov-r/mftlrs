/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.app.Notification
import android.os.SystemClock
import android.widget.Toast
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.getText
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.util.showToast
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

private val log = Logger("FileJob")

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

    // Что не удалось, для итоговой ошибки: «Не удалось скопировать “a.txt” в “Download”»
    protected abstract val failureTitle: String

    // Начало и конец с длительностью — только debug; ошибка операции целиком — и в release. Итоговая ошибка — понятной
    // причиной (FileError); причины нет в словаре — «без понятной причины»: такие строки журнала пополняют словарь
    fun runOn(service: FileJobService) {
        this.service = service
        val name = javaClass.simpleName
        val startMillis = SystemClock.uptimeMillis()
        log.d { "Операция $name: начата" }
        try {
            run()
            log.d { "Операция $name: закончена за ${SystemClock.uptimeMillis() - startMillis} мс" }
            // TODO: Toast
        } catch (e: InterruptedIOException) {
            // TODO
            log.d(e) { "Операция $name прервана через ${SystemClock.uptimeMillis() - startMillis} мс" }
        } catch (e: Exception) {
            val error = e.toFileError()
            if (error.reason == FileErrorReason.OTHER) {
                log.w(e) { "Операция $name: ошибка без понятной причины" }
            } else {
                log.w(e) { "Операция $name: ошибка, причина ${error.reason}" }
            }
            // TODO(mftlrs): островок операций вместо тоста (todo, пункт 17, шаг 9.2)
            service.showToast("$failureTitle\n${error.getText(service)}", Toast.LENGTH_LONG)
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
                            log.w(e) { "Обновление прогресса: ошибка" }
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
