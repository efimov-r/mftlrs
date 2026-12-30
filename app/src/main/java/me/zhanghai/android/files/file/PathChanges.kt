/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.file

import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.PathObservable
import me.zhanghai.android.files.provider.common.observe
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.provider.root.isInClosedFolder
import me.zhanghai.android.files.util.closeSafe
import java.io.IOException

private val log = Logger("Files")

/**
 * Emits when the file or directory changes, at most once per [THROTTLE_INTERVAL_MILLIS]. Never
 * emits if the file system can't observe the path. Starting and stopping the observation may
 * block, so both happen on [Dispatchers.IO]. Was PathObserver.
 * За закрытой папкой следит процесс Shizuku или root: остановился и запущен снова — слежение начинается заново
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Path.observeChanges(): Flow<Unit> =
    if (isInClosedFolder) ClosedFolders.pathChanges.flatMapLatest { observeOnce() } else observeOnce()

private fun Path.observeOnce(): Flow<Unit> =
    callbackFlow {
        val pathObservable = observeOrNull()
        pathObservable?.addObserver { trySend(Unit) }
        awaitClose { pathObservable?.closeSafe() }
    }
        .conflate()
        .flowOn(Dispatchers.IO)

// Слежение со знаком начала: первым — STARTED или UNSUPPORTED (источник следить не умеет или слежение не запустилось),
// дальше — CHANGED на каждое изменение, не чаще раза в THROTTLE_INTERVAL_MILLIS. Для соседей свайпа (FolderCache):
// надёжна ли их копия
enum class PathChangeEvent { STARTED, UNSUPPORTED, CHANGED }

fun Path.changeEvents(): Flow<PathChangeEvent> =
    callbackFlow {
        val pathObservable = observeOrNull()
        send(if (pathObservable != null) PathChangeEvent.STARTED else PathChangeEvent.UNSUPPORTED)
        pathObservable?.addObserver { trySend(PathChangeEvent.CHANGED) }
        awaitClose { pathObservable?.closeSafe() }
    }
        .flowOn(Dispatchers.IO)

private suspend fun Path.observeOrNull(): PathObservable? =
    try {
        runInterruptible { observe(THROTTLE_INTERVAL_MILLIS) }
    } catch (e: UnsupportedOperationException) {
        null
    } catch (e: IOException) {
        log.d(e) { "Слежение за изменениями не запущено: ${toLogString()}" }
        null
    }

private const val THROTTLE_INTERVAL_MILLIS = 1000L
