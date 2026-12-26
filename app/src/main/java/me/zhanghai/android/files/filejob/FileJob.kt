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

    // Вопрос у ✕ на островке: на него операция встаёт на паузу. null — ✕ останавливает сразу
    protected open val stopQuestion: FileJobStopQuestion?
        get() = null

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
        private set

    // Сколько пропущено по ответам в окнах ошибки и конфликта
    internal var skippedCount = 0

    // Цифры и темп на островке: «12 из 40 · 1,2 из 3 ГБ» и «25 МБ/с · ещё 1 мин» или «Ждёт ответа»
    @Volatile
    private var progressFigures = emptyList<String>()
    @Volatile
    private var progressPace = emptyList<String>()

    private val pauser = FileJobPauser { onPauseChange() }

    internal val isPaused: Boolean // уже стоит
        get() = pauser.state == FileJobPause.PAUSED

    // The last notification, to post it again when the pause changes; the text is the one of the pause, null if none.
    private var buildNotification: ((pauseText: String?) -> Notification)? = null

    // Posts the progress as it is now, not skipping it as too soon after the previous one.
    internal var refreshProgress: (() -> Unit)? = null

    // Начало и конец с длительностью — только debug; ошибка операции целиком — и в release. Итоговая ошибка — понятной
    // причиной (FileError); причины нет в словаре — «без понятной причины»: такие строки журнала пополняют словарь
    fun runOn(service: FileJobService) {
        this.service = service
        val name = javaClass.simpleName
        val startMillis = SystemClock.uptimeMillis()
        log.d { "Операция $name: начата" }
        val islandTitle = islandTitle
        if (islandTitle != null) FileJobProgresses.start(id, islandTitle, islandDelayMillis, stopQuestion)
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

    internal fun cancel() {
        isCanceled = true
        releasePause()
    }

    // Стоять больше незачем: операцию отменили или сервис останавливают
    internal fun releasePause() = pauser.release()

    internal fun pause() = pauser.pause()

    internal fun resume() = pauser.resume()

    // Точка, где операция встаёт на паузу. true — стояла
    internal fun awaitResume(): Boolean {
        if (pauser.state == null) return false
        refreshProgress?.invoke() // числа отстают до 0,5 с, а в окне паузы они стоят: пусть будут точными
        return pauser.awaitResume()
    }

    private fun onPauseChange() {
        log.d { "Операция ${javaClass.simpleName}: пауза ${pauser.state}" }
        updateIslandText()
        synchronized(notificationLock) { buildNotification?.let { showNotification(it) } }
        service.onJobPauseChanged()
    }

    // В уведомлении: «Приостановлено · 12 из 40 · …»; null — не на паузе. Слово впереди: в конце длинной строки его
    // обрезало бы. На островке его пишет сама строка (JobRow)
    private val pauseText: String?
        get() = pauser.state?.let { TransferText.join(listOf(service.getString(it.textRes)) + progressFigures) }

    private fun updateIslandText() = FileJobProgresses.update(id) { it.withCurrentText() }

    private fun FileJobProgress.withCurrentText(): FileJobProgress =
        copy(
            text = TransferText.join(progressFigures + progressPace),
            figures = TransferText.join(progressFigures),
            pause = pauser.state
        )

    // Строка на островке — вместе с уведомлением. title null — прежний; pace — скорость и остаток: на время вопроса
    // вместо них «Ждёт ответа»; doneCount из fileCount файлов готово — для вопроса у ✕
    internal fun showProgress(
        title: String?,
        fraction: Float?,
        figures: List<String>,
        pace: List<String> = emptyList(),
        doneCount: Int = 0,
        fileCount: Int = 0
    ) {
        progressFigures = figures
        progressPace = pace
        FileJobProgresses.update(id) {
            it.withCurrentText().copy(
                title = title ?: it.title,
                fraction = fraction,
                doneCount = doneCount,
                fileCount = fileCount
            )
        }
    }

    // Окно с вопросом посреди операции. На паузе — только после «Продолжить», не поверх её окна
    @Throws(InterruptedIOException::class)
    internal fun <T> awaitAnswer(ask: () -> T): T {
        awaitResume()
        if (isCanceled) {
            throw InterruptedIOException()
        }
        progressPace = listOf(service.getString(R.string.file_job_transfer_waiting))
        updateIslandText()
        try {
            return pauser.whileStanding(ask)
        } finally {
            progressPace = emptyList()
            updateIslandText()
        }
    }

    /** [build] gets the text to show instead of the usual one while the job is on pause, null if it isn't. */
    internal fun showNotification(build: (pauseText: String?) -> Notification) {
        synchronized(notificationLock) {
            buildNotification = build
            if (!isFinished) {
                service.notificationManager.notify(id, build(pauseText))
            }
        }
    }

    /**
     * Runs [tick] every second until the job finishes, replacing the previous one: progress is posted when data comes,
     * so without it the notification would freeze when the transfer stalls. On pause nothing changes, so no ticks.
     */
    internal fun setProgressTick(tick: () -> Unit) {
        progressTick = tick
        synchronized(notificationLock) {
            if (progressTicker == null && !isFinished) {
                progressTicker = progressTickExecutor.scheduleWithFixedDelay(
                    {
                        try {
                            if (!isPaused) progressTick?.invoke()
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
