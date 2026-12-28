/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.causeChain
import me.zhanghai.android.files.provider.common.isInterruption
import me.zhanghai.android.files.provider.common.networkFailure
import me.zhanghai.android.files.provider.common.search
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.flatMapLatestWithoutJoin
import java.io.IOException

private val log = Logger("FileList")

/** What is found, and whether the search got everywhere. */
data class SearchRead<T>(
    val stateful: Stateful<List<T>>,
    // Поиск оборвался — найдено не всё; почему. Держится и пока идёт повтор, и после стопа
    val failure: Throwable? = null,
)

/**
 * The results of searching the directory for [query], in parts while searching; searched again
 * on [reloads], the results so far stay until the first part of the new ones. [stops] ends the
 * search: what is found stays as the results. A new search interrupts the unfinished one. With
 * [cached] (back from a jump made from the results), they are the results until a reload.
 * [upperDirectories] — as in directoryFiles(): where to go if the directory is gone.
 * Was SearchFileListLiveData.
 */
fun Path.searchFiles(
    query: String,
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    cached: SearchRead<FileItem>?,
    upperDirectories: List<Path>
): Flow<SearchRead<FileItem>> =
    searchRuns(reloads, stops, cached) { previousFiles ->
        searchFilesOnce(this, query, previousFiles, upperDirectories)
    }

/**
 * Runs of a search by commands: [reloads] — run again with the last results ([searchOnce] keeps them
 * until its first part), [stops] — the last results become final. Without [cached] the first run
 * starts at once.
 */
internal fun <T> searchRuns(
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    cached: SearchRead<T>?,
    searchOnce: (previousFiles: List<T>) -> Flow<Stateful<List<T>>>
): Flow<SearchRead<T>> =
    flow {
        var last = cached ?: SearchRead(Success(emptyList()))
        emitAll(
            merge(reloads.map { true }, stops.map { false })
                .onStart { emit(cached == null) }
                .flatMapLatestWithoutJoin { isRun ->
                    val previous = last
                    if (isRun) {
                        searchOnce(previous.files).map { previous.next(it) }
                    } else {
                        flowOf(previous.stopped())
                    }
                }
                .onEach { last = it }
        )
    }

private val <T> SearchRead<T>.files: List<T>
    get() = stateful.value.orEmpty()

// Остановили сам поиск или его повтор: у оборвавшегося раньше причина остаётся
private fun <T> SearchRead<T>.stopped(): SearchRead<T> =
    SearchRead(if (failure != null) Failure(files, failure) else Success(files), failure)

// Ответ повтора после прежнего (this). Прежняя причина держится до конца повтора, но если раньше не нашлось ничего, —
// только до первой находки: на экране была ошибка вместо списка, а не отметка, и посреди поиска ей появляться незачем
private fun <T> SearchRead<T>.next(stateful: Stateful<List<T>>): SearchRead<T> =
    when (stateful) {
        is Loading ->
            SearchRead(stateful, failure.takeIf { files.isNotEmpty() || stateful.value.isNullOrEmpty() })
        is Success -> SearchRead(stateful)
        is Failure -> {
            // Связи всё ещё нет — прежние находки не пропадают, как и прежний список папки
            val isStillDisconnected = stateful.value.isNullOrEmpty() && stateful.throwable.isNetworkFailure
            val files = if (isStillDisconnected) files else stateful.value.orEmpty()
            SearchRead(Failure(files, stateful.throwable), stateful.throwable)
        }
    }

private val Throwable.isNetworkFailure: Boolean
    get() = causeChain().networkFailure() != null

// Only the latest part matters, so the channel is conflated and sending never blocks. The
// previous results of the same search stay until the first part.
private fun searchFilesOnce(
    directory: Path,
    query: String,
    previousFiles: List<FileItem>,
    upperDirectories: List<Path>
): Flow<Stateful<List<FileItem>>> =
    channelFlow {
        send(Loading(previousFiles))
        val context = currentCoroutineContext()
        val fileList = mutableListOf<FileItem>()
        val stateful: Stateful<List<FileItem>> = try {
            runInterruptible(Dispatchers.IO) {
                directory.search(query, INTERVAL_MILLIS) { paths: List<Path> ->
                    for (path in paths) {
                        // Nobody waits for a cancelled search, it must end itself. Without an exception: as root this
                        // is called on a thread of its own.
                        if (!context.isActive) return@search
                        val fileItem = try {
                            path.loadFileItem()
                        } catch (e: IOException) {
                            if (e.isInterruption) {
                                Thread.currentThread().interrupt() // for the search to see it and stop
                                return@search
                            }
                            // The rest would wait for the same server. Never as root: those files are local.
                            if (e.isNetworkFailure) throw e
                            log.d(e) { "Поиск: пропущен ${path.toLogString()}, не прочитан" }
                            // TODO: Support file without information.
                            continue
                        }
                        fileList.add(fileItem)
                    }
                    if (fileList.isNotEmpty()) {
                        trySend(Loading(fileList.toList()))
                    }
                }
            }
            Success(fileList.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            context.ensureActive() // an interrupted call of a server library ends with an error
            // Папку удалили — как у списка папки: «Не найдено» в поиске читалось бы как «ничего не нашлось». Связи нет —
            // не спрашиваем снова, ждали бы второй таймаут
            val failure = if (e.isNetworkFailure) e else directory.directoryFailure(e, upperDirectories)
            Failure(if (failure is DirectoryNotFoundException) emptyList() else fileList.toList(), failure)
        }
        send(stateful)
    }
        .buffer(Channel.CONFLATED)

private const val INTERVAL_MILLIS = 500L
