/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.file

import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.provider.common.PathObservable
import me.zhanghai.android.files.provider.common.observe
import me.zhanghai.android.files.util.closeSafe
import java.io.Closeable
import java.io.IOException

class PathObserver(path: Path, @MainThread onChange: () -> Unit) : Closeable {
    private var pathObservable: PathObservable? = null

    private var closed = false
    private val lock = Any()

    init {
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            synchronized(lock) {
                if (closed) {
                    return@execute
                }
                pathObservable = try {
                    path.observe(THROTTLE_INTERVAL_MILLIS)
                } catch (e: UnsupportedOperationException) {
                    // Ignored.
                    return@execute
                } catch (e: IOException) {
                    // Ignored.
                    e.printStackTrace()
                    return@execute
                }.apply {
                    val mainHandler = Handler(Looper.getMainLooper())
                    addObserver { mainHandler.post(onChange) }
                }
            }
        }
    }

    override fun close() {
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            synchronized(lock) {
                if (closed) {
                    return@execute
                }
                closed = true
                pathObservable?.closeSafe()
            }
        }
    }
}

/**
 * Emits when the file or directory changes, at most once per [THROTTLE_INTERVAL_MILLIS]. Never
 * emits if the file system can't observe the path. Starting and stopping the observation may
 * block, so both happen on [Dispatchers.IO].
 */
fun Path.observeChanges(): Flow<Unit> =
    callbackFlow {
        val pathObservable = try {
            runInterruptible { observe(THROTTLE_INTERVAL_MILLIS) }
        } catch (e: UnsupportedOperationException) {
            null
        } catch (e: IOException) {
            e.printStackTrace()
            null
        }
        pathObservable?.addObserver { trySend(Unit) }
        awaitClose { pathObservable?.closeSafe() }
    }
        .conflate()
        .flowOn(Dispatchers.IO)

private const val THROTTLE_INTERVAL_MILLIS = 1000L
