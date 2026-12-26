/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.app.Notification
import android.os.SystemClock
import android.widget.Toast
import java8.nio.file.Path
import me.zhanghai.android.files.R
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

    internal var windowTaskId: Int? = null // FileJobService.startJob

    // Guards posting the notification against the job having finished, as the ticker posts from its own thread.
    private val notificationLock = Any()
    private var isFinished = false
    @Volatile
    private var progressTick: (() -> Unit)? = null
    private var progressTicker: ScheduledFuture<*>? = null

    // Что не удалось, для итоговой ошибки: «Не удалось скопировать “a.txt” в “Download”»
    protected abstract val failureTitle: String

    // Заголовок на островке главного экрана, пока файлы ещё считаются: «Копирование в “Download”». null — операции на
    // островке нет (создание, переименование, запись из редактора): её итоговая ошибка — тостом
    protected open val islandTitle: String?
        get() = null

    protected open val islandDelayMillis: Long
        get() = JOB_SHOW_DELAY_MILLIS

    // Файл, который создаёт операция (архив): к нему нет доступа — итоговая ошибка называет папку, а не его
    protected open val createdFile: Path?
        get() = null

    // Что операция делает, для сравнения с такой же (isRepeatedBy). null — не сравнивать: запись из редактора ждёт ответа
    protected open val repeatKey: Any?
        get() = null

    // Работа кончилась. После ошибки операция ещё до 2 с ждёт её показа (fileJobFailureNotices), но уже не идёт
    @Volatile
    private var hasRun = false

    // Отменена из уведомления или с островка: больше не спрашивает, её ошибка — следствие отмены
    @Volatile
    internal var isCanceled = false

    // Сколько пропущено по ответам в окнах ошибки и конфликта
    internal var skippedCount = 0

    @Volatile
    private var progressFigures = emptyList<String>()

    // Начало и конец с длительностью — только debug; ошибка операции целиком — и в release. Итоговая ошибка — понятной
    // причиной (FileError); причины нет в словаре — «без понятной причины»: такие строки журнала пополняют словарь
    fun runOn(service: FileJobService) {
        this.service = service
        val name = javaClass.simpleName
        val startMillis = SystemClock.uptimeMillis()
        log.d { "Операция $name: начата" }
        val islandTitle = islandTitle
        if (islandTitle != null) FileJobProgresses.start(id, islandTitle, islandDelayMillis)
        try {
            try {
                run()
            } finally {
                hasRun = true
            }
            log.d {
                "Операция $name: закончена за ${SystemClock.uptimeMillis() - startMillis} мс, пропущено $skippedCount"
            }
            FileJobProgresses.finish(id) {
                it.copy(fraction = 1f, text = null, result = FileJobResult.Done(skippedCount))
            }
        } catch (e: InterruptedIOException) {
            // TODO
            log.d(e) { "Операция $name прервана через ${SystemClock.uptimeMillis() - startMillis} мс" }
        } catch (e: Exception) {
            if (isCanceled) {
                log.d(e) { "Операция $name: ошибка после отмены" }
            } else {
                onFailure(e, name, isOnIsland = islandTitle != null)
            }
        } finally {
            FileJobProgresses.removeRunning(id)
            synchronized(notificationLock) {
                isFinished = true
                progressTicker?.cancel(false)
            }
            service.notificationManager.cancel(id)
        }
    }

    private fun onFailure(exception: Exception, name: String, isOnIsland: Boolean) {
        val error = createdFile?.let { exception.toFileError(it.toString()) } ?: exception.toFileError()
        if (error.reason == FileErrorReason.OTHER) {
            log.w(exception) { "Операция $name: ошибка без понятной причины" }
        } else {
            log.w(exception) { "Операция $name: ошибка, причина ${error.reason}" }
        }
        val title = failureTitle
        val text = error.getText(service)
        if (isOnIsland) {
            FileJobProgresses.finish(id) {
                // Полоса стоит, где упала; на подготовке доли ещё нет — пустая
                it.copy(title = title, fraction = it.fraction ?: 0f, text = text, result = FileJobResult.Failed)
            }
            fileJobFailureNotices.report(FileJobFailure(id, title, text)) { isCanceled }
        } else {
            service.showToast("$title\n$text", Toast.LENGTH_LONG)
        }
    }

    @Throws(IOException::class)
    protected abstract fun run()

    // job — такая же, а эта ещё идёт (или ждёт запуска): вторую не запускать
    internal fun isRepeatedBy(job: FileJob): Boolean {
        if (hasRun || isCanceled || javaClass != job.javaClass) return false
        val repeatKey = repeatKey
        return repeatKey != null && repeatKey == job.repeatKey
    }

    // Строка на островке — вместе с уведомлением. title null — прежний; pace — скорость и остаток: на время вопроса
    // вместо них «Ждёт ответа»
    internal fun showProgress(
        title: String?,
        fraction: Float?,
        figures: List<String>,
        pace: List<String> = emptyList()
    ) {
        progressFigures = figures
        FileJobProgresses.update(id) {
            it.copy(title = title ?: it.title, fraction = fraction, text = TransferText.join(figures + pace))
        }
    }

    // Окно с вопросом посреди операции
    @Throws(InterruptedIOException::class)
    internal fun <T> awaitAnswer(ask: () -> T): T {
        if (isCanceled) {
            throw InterruptedIOException()
        }
        val figures = progressFigures
        val waitingText = TransferText.join(figures + service.getString(R.string.file_job_transfer_waiting))
        FileJobProgresses.update(id) { it.copy(text = waitingText) }
        try {
            return ask()
        } finally {
            FileJobProgresses.update(id) { it.copy(text = TransferText.join(figures)) }
        }
    }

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
