/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.CancellationSignal
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.FileDescriptorDetachedException
import androidx.core.app.NotificationCompat
import java8.nio.file.AccessMode
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.checkAccess
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.size
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.hasBits
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketException
import java.net.URI
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

private val log = Logger("Upload")

private const val UNCHANGED_MILLIS = 1_000_000_000L // время скачанной копии: другое — приложение в неё писало
private const val MIN_FREE_SPACE = 1L shl 20 // меньше — приложению могло не хватить места
private const val CANCEL_CHECK_MILLIS = 200L // как часто при скачивании смотреть, ждёт ли ещё приложение
private const val LEAKED_MESSAGE = "Remote side was leaked" // ParcelFileDescriptor.Status: своего класса у ошибки нет

// Другое приложение открыло на запись файл, который напрямую ему не отдать: он на сервере, в закрытой папке (Shizuku,
// root) или в папке SAF. Оно пишет в копию на телефоне — обычный файл, mftlrs в записи не участвует, — а закрыло —
// UploadFileJob записывает её на место файла. Сразу в файл нельзя: его не обрезать, обрыв его испортил бы, а повторить
// было бы нечем (decisions.md). Пока копия не отправлена, читать файл — из неё. Операция кончилась, а копия осталась —
// UnsentCopies
internal object UploadCopies {
    private val store by lazy { UploadCopyStore(File(application.noBackupFilesDir, "uploads")) }

    private val handler by lazy { Handler(HandlerThread("mftlrs-uploads").apply { start() }.looper) }

    private val writings = mutableSetOf<Writing>() // только в потоке handler: без ссылки FileObserver перестал бы следить

    // Процесс запущен: остались ли копии с прошлого раза
    fun initialize() {
        handler.post { UnsentCopies.update(store.getWaiting(), isSilent = false) }
    }

    // mode — как у ParcelFileDescriptor, на запись. Скачивает файл, если приложение его не заменяет целиком; signal —
    // приложение передумало ждать: OperationCanceledException
    @Throws(IOException::class)
    fun openForWriting(path: Path, mode: Int, signal: CancellationSignal?): ParcelFileDescriptor {
        val isCreated = mode.hasBits(ParcelFileDescriptor.MODE_CREATE)
        if (path.isLinuxPath) checkWritable(path, isCreated)

        val copy = store.create(path.uriString)
        hold(copy, path)
        try {
            val isReplaced = mode.hasBits(ParcelFileDescriptor.MODE_TRUNCATE)
            val isDownloaded = !isReplaced && download(path, copy, isCreated, signal)
            log.d { "Копия ${copy.id} для ${path.toLogString()}: режим ${mode.toString(16)}, скачана — $isDownloaded" }
            val writing = Writing(copy, isDownloaded)
            return writing.open(mode)
        } catch (e: Exception) {
            release(copy.id)
            store.remove(copy)
            throw e
        }
    }

    // Закрытая папка: прав нет — приложение узнаёт сразу. Сервер не спрашиваем: без связи он не ответил бы, и сохранить
    // было бы некуда
    @Throws(IOException::class)
    private fun checkWritable(path: Path, isCreated: Boolean) {
        try {
            path.checkAccess(AccessMode.WRITE)
        } catch (e: NoSuchFileException) {
            if (!isCreated) throw e
        }
    }

    // Пока файл открыт, сервис операций — на переднем плане (FileJobService.hold). Уведомление Android покажет только
    // через 10 с: обычное сохранение короче
    private fun hold(copy: UploadCopy, path: Path) {
        val notification = fileJobNotificationTemplate.createBuilder(application)
            .setContentTitle(application.getString(R.string.file_job_upload_open_title_format, path.name))
            .setContentIntent(createIslandPendingIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()
        mainExecutor.execute {
            try {
                FileJobService.hold(NotificationIds.FILE_JOB_HOLD + copy.id, notification, application)
            } catch (e: Exception) {
                log.w(e) { "Копия ${copy.id}: сервис операций заранее не запущен" }
            }
        }
    }

    private fun release(copyId: Int) =
        mainExecutor.execute { FileJobService.release(NotificationIds.FILE_JOB_HOLD + copyId) }

    // null — неотправленной копии нет, читать сам файл
    fun openForReading(path: Path): ParcelFileDescriptor? =
        try {
            findFile(path)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        } catch (e: FileNotFoundException) {
            log.d(e) { "Копию отправили раньше, чем открыли: ${path.toLogString()}" }
            null
        }

    private fun findFile(path: Path): File? = if (store.isEmpty) null else store.find(path.uriString)?.file

    // Размер и дата файла, пока копия не отправлена; null — копии нет
    fun findAttributes(path: Path): BasicFileAttributes? =
        try {
            findFile(path)?.let { Files.readAttributes(it.toPath(), BasicFileAttributes::class.java) }
        } catch (e: IOException) {
            log.d(e) { "Копию отправили раньше, чем спросили о ней: ${path.toLogString()}" }
            null
        }

    fun sendAgain(id: Int) {
        handler.post { store.find(id)?.let { send(it) } }
    }

    // Пока идёт отправка, не удаляем
    fun delete(id: Int) {
        handler.post {
            val copy = store.getWaiting().find { it.id == id } ?: return@post
            log.i { "Копия ${copy.id} удалена без отправки" }
            store.remove(copy)
            UnsentCopies.update(store.getWaiting(), isSilent = true)
        }
    }

    // Для UploadFileJob: что отправлять; null — операция кончилась
    fun nextToSend(path: Path): UploadCopy? = store.nextToSend(path.uriString)

    fun onSent(copy: UploadCopy) = store.remove(copy)

    // Операция кончилась, чем бы ни кончилась: об ошибке или остановке человек уже знает
    fun onSendingEnd(path: Path) {
        store.stopSending(path.uriString)
        UnsentCopies.update(store.getWaiting(), isSilent = true)
    }

    private fun send(copy: UploadCopy) {
        val target = copy.target
        if (!store.startSending(target)) { // операция этого файла уже идёт и возьмёт копию сама
            release(copy.id)
            return
        }

        UnsentCopies.update(store.getWaiting(), isSilent = true)
        mainExecutor.execute {
            try {
                FileJobService.upload(Paths.get(URI.create(target)), application) { release(copy.id) }
            } catch (e: Exception) { // Android не дал запустить сервис из фона
                log.w(e) { "Отправка не началась" }
                release(copy.id)
                store.stopSending(target)
                UnsentCopies.update(store.getWaiting(), isSilent = false)
            }
        }
    }

    // false — файла ещё нет
    @Throws(IOException::class)
    private fun download(path: Path, copy: UploadCopy, isCreated: Boolean, signal: CancellationSignal?): Boolean {
        val size: Long
        val input = try {
            val unsent = findFile(path)?.takeIf { it.exists() }
            size = unsent?.length() ?: path.size()
            unsent?.inputStream() ?: path.newInputStream()
        } catch (e: NoSuchFileException) {
            if (isCreated) return false
            throw e
        }
        input.use {
            copy.file.outputStream().use { output ->
                it.copyTo(output, CANCEL_CHECK_MILLIS) { signal?.throwIfCanceled() }
            }
        }
        // FTP не отличает обрыв от конца файла: недокачанная копия заменила бы собой целый файл
        val copiedSize = copy.file.length()
        if (copiedSize < size) throw SocketException("Downloaded $copiedSize of $size bytes")
        copy.file.setLastModified(UNCHANGED_MILLIS)
        return true
    }

    private fun onWritten(copy: UploadCopy) {
        val isIncomplete = copy.directory.usableSpace < MIN_FREE_SPACE
        try {
            store.add(copy, isIncomplete)
        } catch (e: IOException) {
            log.w(e) { "Копия ${copy.id} не принята" }
            release(copy.id)
            return
        }
        if (isIncomplete) {
            log.w { "Копия ${copy.id}: на телефоне нет места, могла записаться не целиком — не отправляется" }
            release(copy.id)
            UnsentCopies.update(store.getWaiting(), isSilent = false)
        } else {
            send(copy)
        }
    }

    // Запись кончилась, когда пришло и то и другое: чем её закончило приложение (OnCloseListener) и что файл закрыт
    // (FileObserver). Одного мало: detachFd сообщает о себе раньше, чем файл дописан, а закрытый файл — это и упавшее
    // приложение
    private class Writing(
        private val copy: UploadCopy,
        private val isDownloaded: Boolean,
    ) : FileObserver(copy.file, CLOSE_WRITE), ParcelFileDescriptor.OnCloseListener {
        private val downloadedSize = copy.file.length()

        private var hasStatus = false
        private var failure: IOException? = null
        private var isFileClosed = false

        fun open(mode: Int): ParcelFileDescriptor {
            handler.post { writings += this }
            startWatching()
            return try {
                ParcelFileDescriptor.open(copy.file, mode, handler, this)
            } catch (e: IOException) {
                end()
                throw e
            }
        }

        override fun onClose(e: IOException?) {
            log.d { "Копия ${copy.id}: приложение закрыло — ${e ?: "обычно"}" }
            hasStatus = true
            failure = e?.takeUnless { it is FileDescriptorDetachedException || it.message == LEAKED_MESSAGE }
            check()
        }

        override fun onEvent(event: Int, path: String?) {
            if (event and CLOSE_WRITE == 0) return // о конце слежения сообщает сюда же

            handler.post {
                log.d { "Копия ${copy.id}: файл закрыт, ${copy.file.length()} Б" }
                isFileClosed = true
                check()
            }
        }

        private fun check() {
            if (!hasStatus || !isFileClosed) return

            end()
            val failure = failure
            when {
                failure != null -> {
                    log.w(failure) { "Копия ${copy.id}: приложение не дописало файл — не отправляется" }
                    release(copy.id)
                    store.remove(copy)
                }
                isDownloaded && copy.file.lastModified() == UNCHANGED_MILLIS && copy.file.length() == downloadedSize -> {
                    log.d { "Копия ${copy.id}: не изменилась" }
                    release(copy.id)
                    store.remove(copy)
                }
                else -> onWritten(copy)
            }
        }

        private fun end() {
            stopWatching()
            handler.post { writings -= this }
        }
    }
}

private val Path.uriString: String
    get() = toUri().toString()
