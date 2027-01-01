/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.annotation.MainThread
import java8.nio.file.Path
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.util.ForegroundNotificationManager
import me.zhanghai.android.files.util.WakeWifiLock
import me.zhanghai.android.files.util.removeFirst
import java.util.concurrent.Executors
import java.util.concurrent.Future
import me.zhanghai.android.files.compat.removeFirstCompat

private val log = Logger("FileJob")

class FileJobService : Service() {
    private lateinit var wakeWifiLock: WakeWifiLock

    internal lateinit var notificationManager: ForegroundNotificationManager
        private set

    private val executorService = Executors.newCachedThreadPool()

    private val runningJobs = mutableMapOf<FileJob, Future<*>>()

    override fun onCreate() {
        super.onCreate()

        wakeWifiLock = WakeWifiLock(FileJobService::class.java.simpleName)
        notificationManager = ForegroundNotificationManager(this)
        instance = this

        holds.forEach { (id, notification) -> notificationManager.notify(id, notification) }
        while (pendingJobs.isNotEmpty()) {
            startJob(pendingJobs.removeFirstCompat())
        }
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private val jobCount: Int
        get() = synchronized(runningJobs) { runningJobs.size }

    private fun isArchiveBeingExtracted(archiveFile: Path): Boolean =
        synchronized(runningJobs) {
            runningJobs.keys.any { job ->
                job is CopyFileJob && job.sources.any { it.isArchivePath && it.archiveFile == archiveFile }
            }
        }

    private fun startJob(job: FileJob) {
        // Synchronize on runningJobs to prevent a job from removing itself before being added.
        synchronized(runningJobs) {
            val future = executorService.submit {
                try {
                    job.runOn(this)
                } finally {
                    _jobFinishes.tryEmit(Unit)
                }
                synchronized(runningJobs) {
                    runningJobs.remove(job)
                    updateWakeWifiLockLocked()
                }
            }
            runningJobs[job] = future
            updateWakeWifiLockLocked()
        }
    }

    private fun findRepeatedJob(job: FileJob): FileJob? =
        synchronized(runningJobs) { runningJobs.keys.find { it.isRepeatedBy(job) } }

    private fun findJob(id: Int): FileJob? = synchronized(runningJobs) { runningJobs.keys.find { it.id == id } }

    private fun cancelJob(id: Int) {
        synchronized(runningJobs) {
            runningJobs.removeFirst { it.key.id == id }?.let { (job, future) ->
                job.cancel()
                future.cancel(true)
            }
            updateWakeWifiLockLocked()
        }
    }

    internal fun onJobPauseChanged() {
        synchronized(runningJobs) { updateWakeWifiLockLocked() }
    }

    override fun onDestroy() {
        super.onDestroy()

        instance = null

        synchronized(runningJobs) {
            while (runningJobs.isNotEmpty()) {
                val (job, future) = runningJobs.removeFirst()
                future.cancel(true)
                job.releasePause()
            }
            updateWakeWifiLockLocked()
        }
    }

    // Synchronize on runningJobs to avoid the potential race condition that the lock is
    // acquired after all jobs are finished in a very short time.
    // A paused job does nothing, maybe for hours, so it doesn't keep the device awake.
    private fun updateWakeWifiLockLocked() {
        wakeWifiLock.isAcquired = runningJobs.keys.any { !it.isPaused }
    }

    companion object {
        private var instance: FileJobService? = null

        private val pendingJobs = mutableListOf<FileJob>()

        private val holds = mutableMapOf<Int, Notification>() // hold

        // A job has finished (done, failed or canceled): the main screen reads the storage space
        // in its title again.
        private val _jobFinishes =
            MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val jobFinishes: SharedFlow<Unit> = _jobFinishes.asSharedFlow()

        val runningJobCount: Int
            @MainThread
            get() = instance?.jobCount ?: 0

        // Из архива сейчас извлекаются файлы, в том числе на паузе
        @MainThread
        fun isExtractingFrom(archiveFile: Path): Boolean = instance?.isArchiveBeingExtracted(archiveFile) == true

        // windowTaskId (Activity.getTaskId) — окно, из которого начата операция: её вопросы — над ним. null — начата
        // извне, окна нет. Такая же уже идёт (второй тап) — не запускается; строка той на островке видна — «Уже идёт» на
        // ней, ещё нет — молча
        @MainThread
        private fun startJob(job: FileJob, context: Context, windowTaskId: Int?) {
            job.windowTaskId = windowTaskId
            val instance = instance
            val repeatedJob = instance?.findRepeatedJob(job) ?: pendingJobs.find { it.isRepeatedBy(job) }
            if (repeatedJob != null) {
                log.d { "Операция ${job.javaClass.simpleName}: такая же уже идёт, не запущена" }
                FileJobProgresses.repeat(repeatedJob.id)
                return
            }
            if (instance != null) {
                instance.startJob(job)
            } else {
                pendingJobs.add(job)
                context.startService(Intent(context, FileJobService::class.java))
            }
        }

        fun archive(
            sources: List<Path>,
            archiveFile: Path,
            format: Int,
            filter: Int,
            password: String?,
            context: Context,
            windowTaskId: Int?
        ) {
            startJob(ArchiveFileJob(sources, archiveFile, format, filter, password), context, windowTaskId)
        }

        fun copy(sources: List<Path>, targetDirectory: Path, context: Context, windowTaskId: Int?) {
            startJob(CopyFileJob(sources, targetDirectory), context, windowTaskId)
        }

        fun create(path: Path, createDirectory: Boolean, context: Context, windowTaskId: Int?) {
            startJob(CreateFileJob(path, createDirectory), context, windowTaskId)
        }

        // onDeleted — в главном потоке, когда удалено всё; пропустили, остановили или ошибка — не вызывается
        fun delete(
            paths: List<Path>,
            context: Context,
            windowTaskId: Int?,
            onDeleted: (() -> Unit)? = null
        ) {
            startJob(DeleteFileJob(paths, onDeleted), context, windowTaskId)
        }

        fun move(sources: List<Path>, targetDirectory: Path, context: Context, windowTaskId: Int?) {
            startJob(MoveFileJob(sources, targetDirectory), context, windowTaskId)
        }

        fun installApk(file: Path, context: Context, windowTaskId: Int?) {
            startJob(InstallApkJob(file), context, windowTaskId)
        }

        fun open(
            file: Path,
            mimeType: MimeType,
            withChooser: Boolean,
            context: Context,
            windowTaskId: Int?
        ) {
            startJob(OpenFileJob(file, mimeType, withChooser), context, windowTaskId)
        }

        fun rename(path: Path, newName: String, context: Context, windowTaskId: Int?) {
            startJob(RenameFileJob(path, newName), context, windowTaskId)
        }

        fun restoreSeLinuxContext(path: Path, recursive: Boolean, context: Context, windowTaskId: Int?) {
            startJob(RestoreFileSeLinuxContextJob(path, recursive), context, windowTaskId)
        }

        // «Сохранить как» закрывается сразу
        fun save(source: Path, target: Path, context: Context) {
            startJob(SaveFileJob(source, target), context, windowTaskId = null)
        }

        fun setGroup(
            path: Path,
            group: PosixGroup,
            recursive: Boolean,
            context: Context,
            windowTaskId: Int?
        ) {
            startJob(SetFileGroupJob(path, group, recursive), context, windowTaskId)
        }

        fun setMode(
            path: Path,
            mode: Set<PosixFileModeBit>,
            recursive: Boolean,
            uppercaseX: Boolean,
            context: Context,
            windowTaskId: Int?
        ) {
            startJob(SetFileModeJob(path, mode, recursive, uppercaseX), context, windowTaskId)
        }

        fun setOwner(
            path: Path,
            owner: PosixUser,
            recursive: Boolean,
            context: Context,
            windowTaskId: Int?
        ) {
            startJob(SetFileOwnerJob(path, owner, recursive), context, windowTaskId)
        }

        fun setSeLinuxContext(
            path: Path,
            seLinuxContext: String,
            recursive: Boolean,
            context: Context,
            windowTaskId: Int?
        ) {
            startJob(SetFileSeLinuxContextJob(path, seLinuxContext, recursive), context, windowTaskId)
        }

        // Копия файла, который записало другое приложение (UploadCopies). Android может не дать запустить сервис из
        // фона — IllegalStateException. onShown — уведомление операции показано, или она кончилась
        @MainThread
        fun upload(file: Path, context: Context, onShown: () -> Unit) {
            startJob(UploadFileJob(file, onShown), context, windowTaskId = null)
        }

        // Сервис нужен на переднем плане раньше операции: вывести его туда Android даёт, пока на экране приложение,
        // которое открыло файл, а закрыть файл оно может уже из фона. Android может не дать — IllegalStateException
        @MainThread
        fun hold(id: Int, notification: Notification, context: Context) {
            holds[id] = notification
            val instance = instance
            if (instance != null) {
                instance.notificationManager.notify(id, notification)
            } else {
                context.startService(Intent(context, FileJobService::class.java))
            }
        }

        // Только когда уведомление операции уже показано: с переднего плана сервис назад из фона не пустят
        @MainThread
        fun release(id: Int) {
            if (holds.remove(id) != null) instance?.notificationManager?.cancel(id)
        }

        // getContent — в потоке операции; listener — в главном потоке, чем бы запись ни кончилась
        fun write(
            file: Path,
            getContent: () -> ByteArray,
            context: Context,
            windowTaskId: Int?,
            listener: ((WriteFileResult) -> Unit)?
        ) {
            startJob(WriteFileJob(file, getContent, listener), context, windowTaskId)
        }

        // «Отмена» и «Остановить» в уведомлении, ✕ на островке (после вопроса, StopJobPage, или сразу): идущую —
        // отменить, у кончившейся — убрать строку с островка
        @MainThread
        fun cancelJob(id: Int) {
            pendingJobs.removeFirst { it.id == id }
            instance?.cancelJob(id)
            FileJobProgresses.remove(id)
        }

        // Стоит, пока не ответят: «Продолжить» или «Остановить» — в окне у ✕ или в уведомлении
        @MainThread
        fun pauseJob(id: Int) {
            instance?.findJob(id)?.pause()
        }

        @MainThread
        fun resumeJob(id: Int) {
            instance?.findJob(id)?.resume()
        }
    }
}
