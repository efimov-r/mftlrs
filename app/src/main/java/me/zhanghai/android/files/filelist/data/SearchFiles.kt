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
import me.zhanghai.android.files.provider.common.isInterruption
import me.zhanghai.android.files.provider.common.search
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.flatMapLatestWithoutJoin
import java.io.IOException

private val log = Logger("FileList")

/**
 * The results of searching the directory for [query], in parts while searching; searched again
 * on [reloads], the results so far stay until the first part of the new ones. [stops] ends the
 * search: what is found stays as the results. A new search interrupts the unfinished one. With
 * [cachedFiles] (back from a jump made from the results), they are the results until a reload.
 * Was SearchFileListLiveData.
 */
fun Path.searchFiles(
    query: String,
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    cachedFiles: List<FileItem>? = null
): Flow<Stateful<List<FileItem>>> =
    searchRuns(reloads, stops, cachedFiles) { previousFiles -> searchFilesOnce(this, query, previousFiles) }

/**
 * Runs of a search by commands: [reloads] — run again with the last results ([searchOnce] keeps them
 * until its first part), [stops] — the last results become final. Without [cachedFiles] the first run
 * starts at once.
 */
internal fun <T> searchRuns(
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    cachedFiles: List<T>?,
    searchOnce: (previousFiles: List<T>) -> Flow<Stateful<List<T>>>
): Flow<Stateful<List<T>>> =
    flow {
        var files = cachedFiles.orEmpty()
        emitAll(
            merge(reloads.map { true }, stops.map { false })
                .onStart { emit(cachedFiles == null) }
                .flatMapLatestWithoutJoin { isRun ->
                    if (isRun) searchOnce(files) else flowOf<Stateful<List<T>>>(Success(files))
                }
                .onEach { stateful -> stateful.value?.let { files = it } }
        )
    }

// Only the latest part matters, so the channel is conflated and sending never blocks. The
// previous results of the same search stay until the first part.
private fun searchFilesOnce(
    directory: Path,
    query: String,
    previousFiles: List<FileItem>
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
            Failure(fileList.toList(), e)
        }
        send(stateful)
    }
        .buffer(Channel.CONFLATED)

private const val INTERVAL_MILLIS = 500L
