/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.observeChanges
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.isRegularFile
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.storage.ServerConnectionProblem
import me.zhanghai.android.files.storage.serverConnectionProblem
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException
import kotlin.coroutines.CoroutineContext

private val log = Logger("FileList")

/**
 * The files of the directory, read at once, on [reloads] and when the directory changes. Changes
 * while the screen isn't shown ([isShown] is false) are only noted, and the directory is read
 * again once it's shown. A new read interrupts the unfinished one and doesn't wait for it to
 * end. Was FileListLiveData.
 * cachedFiles — список папки из кэша крошек: сразу как прочитанный, первое чтение — без «Загрузки» (список уже на
 * экране, индикатор обновления не нужен). stops — перечитывание прерывается, прежний список отдаётся как готовый
 * (тап по крутящемуся «Обновить»); чтение с нуля не прерывается — отдать нечего
 */
fun Path.directoryFiles(
    isShown: StateFlow<Boolean>,
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    cachedFiles: List<FileItem>? = null,
): Flow<Stateful<List<FileItem>>> =
    directoryReads(
        changes = observeChanges(),
        isShown = isShown,
        reloads = reloads,
        stops = stops,
        cachedFiles = cachedFiles,
        read = { readDirectoryFiles() },
        toFailure = { fileInsteadOfDirectory(it) ?: it },
    )

// Чтения папки по командам, без самой папки — для тестов
internal fun <T> directoryReads(
    changes: Flow<Unit>,
    isShown: StateFlow<Boolean>,
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    cachedFiles: List<T>?,
    read: suspend () -> List<T>,
    toFailure: suspend (Exception) -> Throwable,
): Flow<Stateful<List<T>>> =
    channelFlow {
        val loads = Channel<Boolean>(Channel.CONFLATED) // true — прочитать, false — прервать перечитывание
        loads.trySend(true)
        var isChangedWhileHidden = false
        launch { reloads.collect { loads.send(true) } }
        launch {
            changes.collect {
                if (isShown.value) {
                    loads.send(true)
                } else {
                    isChangedWhileHidden = true
                }
            }
        }
        launch {
            isShown.collect { shown ->
                if (shown && isChangedWhileHidden) {
                    isChangedWhileHidden = false
                    loads.send(true)
                }
            }
        }

        var files: List<T>? = cachedFiles
        var isSilentLoad = cachedFiles != null
        var isReading = false
        launch {
            stops.collect {
                val stoppedFiles = files
                if (!isReading || stoppedFiles == null) return@collect
                isReading = false
                loads.send(false)
                send(Success(stoppedFiles))
            }
        }
        if (cachedFiles != null) send(Success(cachedFiles))
        var readJob: Job? = null
        loads.receiveAsFlow().collect { isLoad ->
            // Не collectLatest: он ждал бы конца отменённого чтения, а сервер может молчать до таймаута (gotchas.md).
            // Прежнее чтение дорабатывает рядом, его ответ отбрасывается
            readJob?.cancel()
            if (!isLoad) return@collect // стоп: прежний список уже отдан
            readJob = launch(start = CoroutineStart.UNDISPATCHED) {
                isReading = true
                if (isSilentLoad) isSilentLoad = false else send(Loading(files))
                val stateful: Stateful<List<T>> = try {
                    Success(read())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Прерванное чтение сервера приходит ошибкой (gotchas.md): после стопа или нового чтения — не сбой
                    ensureActive()
                    Failure(files, toFailure(e))
                }
                ensureActive()
                files = stateful.value
                isReading = false
                send(stateful)
            }
        }
    }

/**
 * The path that couldn't be read as a directory is a file: a storage path, a server link or "Go
 * to" may point at one. The screen opens its parent instead, see FileListViewModel.
 */
class PathIsFileException(val path: Path, cause: Throwable) : IOException(path.toString(), cause)

// Asks whether the path is a file only if the server answered: after a network failure the
// question would wait for the timeout once more. Not inside archives: an archive error isn't about
// the path.
private suspend fun Path.fileInsteadOfDirectory(exception: Exception): PathIsFileException? {
    if (isArchivePath) {
        return null
    }
    val problem = exception.serverConnectionProblem()
    if (problem != ServerConnectionProblem.NO_FOLDER && problem != ServerConnectionProblem.OTHER) {
        return null
    }
    val isFile = runInterruptible(Dispatchers.IO) { isRegularFile() }
    return if (isFile) PathIsFileException(this, exception) else null
}

// Папка целиком, один раз, без слежения и «Загрузки» — для соседей свайпа (FolderCache): тот же список, что у
// directoryFiles
suspend fun Path.readDirectoryFiles(): List<FileItem> {
    val context = currentCoroutineContext()
    return runInterruptible(Dispatchers.IO) { readDirectory(this, context) }
}

// Blocking, call on a background thread. Отменённое чтение останавливается перед следующим файлом: рядом может идти новое
// чтение той же папки, а клиенты серверов отдают атрибуты из листинга один раз — брошенное забрало бы их у нового.
// По context, а не Thread.interrupted(): sshj и smbj флаг прерывания снимают
@Throws(IOException::class)
private fun readDirectory(directory: Path, context: CoroutineContext): List<FileItem> =
    directory.newDirectoryStream().use { directoryStream ->
        val fileList = mutableListOf<FileItem>()
        for (path in directoryStream) {
            context.ensureActive()
            try {
                fileList.add(path.loadFileItem())
            } catch (e: DirectoryIteratorException) {
                // TODO: Ignoring such a file can be misleading and we need to support files without
                //  information.
                log.d(e) { "Пропущен ${path.toLogString()}: не прочитан" }
            } catch (e: IOException) {
                log.d(e) { "Пропущен ${path.toLogString()}: не прочитан" }
            }
        }
        fileList
    }
