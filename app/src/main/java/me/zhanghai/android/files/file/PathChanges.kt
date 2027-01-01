/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026, 2027.
 */

package me.zhanghai.android.files.file

import android.os.SystemClock
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.ConnectionPathObservable
import me.zhanghai.android.files.provider.common.PathObservable
import me.zhanghai.android.files.provider.common.causeChain
import me.zhanghai.android.files.provider.common.networkFailure
import me.zhanghai.android.files.provider.common.observe
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.provider.root.isInClosedFolder
import me.zhanghai.android.files.provider.smb.isSmbPath
import me.zhanghai.android.files.util.closeSafe
import java.io.IOException

private val log = Logger("Files")

/**
 * Emits when the file or directory changes, at most once per [THROTTLE_INTERVAL_MILLIS]. Never
 * emits if the file system can't observe the path. Starting and stopping the observation may
 * block, so both happen on [Dispatchers.IO]. Was PathObserver.
 * За закрытой папкой следит процесс Shizuku или root: остановился и запущен снова — слежение начинается заново.
 * SMB — то же после обрыва связи, пока [isShown]: см. reconnectingChanges
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Path.observeChanges(isShown: StateFlow<Boolean>): Flow<Unit> =
    when {
        isInClosedFolder -> ClosedFolders.pathChanges.flatMapLatest { observeOnce() }
        isSmbPath ->
            reconnectingChanges(isShown) {
                runInterruptible { observe(THROTTLE_INTERVAL_MILLIS) as ConnectionPathObservable }
            }
                .conflate()
                .flowOn(Dispatchers.IO)
        else -> observeOnce()
    }

/**
 * Слежение, которое обрывается вместе с соединением. Оборвалось — начать заново и сообщить об изменении: что было без
 * слежения, неизвестно. Не вышло — повторять через [retryMillis], каждый раз вдвое реже. Папка не на экране — сеть не
 * трогать, вернутся — попробовать сразу. Повторяется только сбой связи: неверный пароль раз за разом — повод серверу
 * закрыть вход
 */
internal fun reconnectingChanges(
    isShown: StateFlow<Boolean>,
    retryMillis: LongRange = 1_000L..30_000L,
    now: () -> Long = SystemClock::elapsedRealtime,
    observe: suspend () -> ConnectionPathObservable,
): Flow<Unit> =
    channelFlow {
        var isRestart = false
        var delayMillis = 0L
        while (true) {
            var watchedMillis = 0L
            try {
                val observable = observe()
                val startMillis = now()
                try {
                    observable.addObserver { trySend(Unit) }
                    if (isRestart) {
                        log.d { "Слежение восстановлено" }
                        send(Unit)
                    }
                    observable.connectionLoss.join()
                } finally {
                    observable.closeSafe()
                }
                watchedMillis = now() - startMillis
            } catch (e: UnsupportedOperationException) {
                return@channelFlow
            } catch (e: IOException) {
                ensureActive() // прерванный запрос к серверу приходит ошибкой (gotchas.md)
                if (e.causeChain().networkFailure() == null) {
                    log.d(e) { "Слежение за изменениями не запущено" }
                    return@channelFlow
                }
                log.d { "Слежение за изменениями не запущено: нет связи" }
            }
            isRestart = true
            // Соединение, которое рвётся сразу, — тоже неудача
            delayMillis = if (watchedMillis >= retryMillis.last) 0L else (delayMillis * 2).coerceIn(retryMillis)
            withTimeoutOrNull(delayMillis) { isShown.first { !it } }
            isShown.first { it }
        }
    }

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
