/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

// Уборка после отмены (удалить недописанный файл) должна дойти до сервера, а OkHttp при флаге прерывания сразу бросает
// InterruptedIOException. Снимает флаг на время block и возвращает после
inline fun <R> withInterruptCleared(block: () -> R): R {
    val wasInterrupted = Thread.interrupted()
    try {
        return block()
    } finally {
        if (wasInterrupted) Thread.currentThread().interrupt()
    }
}
