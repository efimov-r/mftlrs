/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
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

private val log = Logger("FileList")

/**
 * The files of the directory, read at once, on [reloads] and when the directory changes. Changes
 * while the screen isn't shown ([isShown] is false) are only noted, and the directory is read
 * again once it's shown. A new read interrupts the unfinished one. Was FileListLiveData.
 * cachedFiles — список папки из кэша крошек: сразу как прочитанный, первое чтение — без «Загрузки» (список уже на
 * экране, индикатор обновления не нужен)
 */
fun Path.directoryFiles(
    isShown: StateFlow<Boolean>,
    reloads: Flow<Unit>,
    cachedFiles: List<FileItem>? = null,
): Flow<Stateful<List<FileItem>>> =
    channelFlow {
        val loads = Channel<Unit>(Channel.CONFLATED)
        loads.trySend(Unit)
        var isChangedWhileHidden = false
        launch { reloads.collect { loads.send(Unit) } }
        launch {
            observeChanges().collect {
                if (isShown.value) {
                    loads.send(Unit)
                } else {
                    isChangedWhileHidden = true
                }
            }
        }
        launch {
            isShown.collect { shown ->
                if (shown && isChangedWhileHidden) {
                    isChangedWhileHidden = false
                    loads.send(Unit)
                }
            }
        }

        var files: List<FileItem>? = cachedFiles
        var isSilentLoad = cachedFiles != null
        if (cachedFiles != null) send(Success(cachedFiles))
        loads.receiveAsFlow().collectLatest {
            if (isSilentLoad) isSilentLoad = false else send(Loading(files))
            val stateful: Stateful<List<FileItem>> = try {
                Success(runInterruptible(Dispatchers.IO) { readDirectory(this@directoryFiles) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Failure(files, this@directoryFiles.fileInsteadOfDirectory(e) ?: e)
            }
            files = stateful.value
            send(stateful)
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
suspend fun Path.readDirectoryFiles(): List<FileItem> = runInterruptible(Dispatchers.IO) { readDirectory(this) }

// Blocking, call on a background thread.
@Throws(IOException::class)
private fun readDirectory(directory: Path): List<FileItem> =
    directory.newDirectoryStream().use { directoryStream ->
        val fileList = mutableListOf<FileItem>()
        for (path in directoryStream) {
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
