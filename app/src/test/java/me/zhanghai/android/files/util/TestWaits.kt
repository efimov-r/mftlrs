/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

// Ждёт, не замечая прерывания, — как сетевой вызов; не дольше 20 с, чтобы сломанный тест не завис
internal fun CountDownLatch.awaitUninterruptibly() {
    val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
    var isInterrupted = false
    while (count > 0 && System.nanoTime() < deadlineNanos) {
        try {
            await(deadlineNanos - System.nanoTime(), TimeUnit.NANOSECONDS)
        } catch (e: InterruptedException) {
            isInterrupted = true
        }
    }
    if (isInterrupted) Thread.currentThread().interrupt()
}

internal suspend fun StateFlow<Int>.awaitSubscriber() {
    first { it > 0 }
}
