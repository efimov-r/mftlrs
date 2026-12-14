/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.search
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException

private val log = Logger("FileList")

/**
 * The results of searching the directory for [query], in parts while searching; searched again
 * on [reloads]. A new search interrupts the unfinished one. With [cachedFiles] (back from a jump
 * made from the results), they are the results until a reload. Was SearchFileListLiveData.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Path.searchFiles(
    query: String,
    reloads: Flow<Unit>,
    cachedFiles: List<FileItem>? = null
): Flow<Stateful<List<FileItem>>> {
    if (cachedFiles != null) {
        return reloads
            .flatMapLatest { searchFilesOnce(this, query) }
            .onStart { emit(Success(cachedFiles)) }
    }
    return reloads
        .onStart { emit(Unit) }
        .flatMapLatest { searchFilesOnce(this, query) }
}

// Only the latest part matters, so the channel is conflated and sending never blocks.
private fun searchFilesOnce(directory: Path, query: String): Flow<Stateful<List<FileItem>>> =
    channelFlow {
        send(Loading(emptyList()))
        val fileList = mutableListOf<FileItem>()
        val stateful: Stateful<List<FileItem>> = try {
            runInterruptible(Dispatchers.IO) {
                directory.search(query, INTERVAL_MILLIS) { paths: List<Path> ->
                    for (path in paths) {
                        val fileItem = try {
                            path.loadFileItem()
                        } catch (e: IOException) {
                            log.d(e) { "Поиск: пропущен ${path.toLogString()}, не прочитан" }
                            // TODO: Support file without information.
                            continue
                        }
                        fileList.add(fileItem)
                    }
                    trySend(Loading(fileList.toList()))
                }
            }
            Success(fileList.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Failure(fileList.toList(), e)
        }
        send(stateful)
    }
        .buffer(Channel.CONFLATED)

private const val INTERVAL_MILLIS = 500L
