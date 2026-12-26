/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import androidx.annotation.StringRes
import me.zhanghai.android.files.R
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

// Пауза операции: ✕ на островке ставит на неё и спрашивает, остановить ли (StopJobPage)
enum class FileJobPause(@StringRes val textRes: Int) {
    PAUSING(R.string.file_job_pausing), // попросили; встанет в ближайшей точке: между файлами или частями большого файла
    PAUSED(R.string.file_job_paused),
}

// Поток операции сам ждёт в awaitResume. pause, resume, release — из любого потока. onChange — после смены state, без
// замка: состояние в нём читать заново
internal class FileJobPauser(private val onChange: () -> Unit) {
    private val lock = ReentrantLock()
    private val resumed = lock.newCondition()
    private var isStanding = false // поток операции ждёт — здесь или ответа в окне вопроса
    private var isReleased = false

    @Volatile
    var state: FileJobPause? = null // null — идёт
        private set

    fun pause() {
        lock.withLock {
            if (isReleased || state != null) return
            state = if (isStanding) FileJobPause.PAUSED else FileJobPause.PAUSING
        }
        onChange()
    }

    fun resume() {
        lock.withLock {
            if (state == null) return
            state = null
            resumed.signalAll()
        }
        onChange()
    }

    // Операция кончается (отмена, остановка сервиса): не стоит и на паузу больше не встаёт
    fun release() {
        lock.withLock {
            isReleased = true
            state = null
            resumed.signalAll()
        }
    }

    // Точка, где операция может встать. true — стояла. Прервали — флаг прерывания остаётся: остановит проверка после
    // вызова, как у идущей
    fun awaitResume(): Boolean {
        lock.withLock {
            if (state == null) return false
            state = FileJobPause.PAUSED
            isStanding = true
        }
        onChange()
        lock.withLock {
            try {
                while (state != null) resumed.await()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                isStanding = false
            }
        }
        return true
    }

    // Операция ждёт ответа в окне вопроса — и так стоит: пауза сразу PAUSED
    fun <T> whileStanding(block: () -> T): T {
        lock.withLock { isStanding = true }
        try {
            return block()
        } finally {
            lock.withLock { isStanding = false }
        }
    }
}
