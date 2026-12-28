/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

// flatMapLatest, который не ждёт конца отменённого потока: сетевой вызов прерыванию может не поддаться, и новое значение
// ждало бы его до таймаута (gotchas.md, «collectLatest ждёт отменённый блок»). Прежний поток отменён и дорабатывает
// рядом, его значения больше не приходят
fun <T, R> Flow<T>.flatMapLatestWithoutJoin(transform: suspend (T) -> Flow<R>): Flow<R> =
    channelFlow {
        var job: Job? = null
        collect { value ->
            job?.cancel()
            job = launch(start = CoroutineStart.UNDISPATCHED) {
                transform(value).collect {
                    ensureActive()
                    send(it)
                }
            }
        }
    }
