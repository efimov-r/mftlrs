/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

// Операции для островка главного экрана — общие для всех окон. Пишут сами операции (FileJob) из своих потоков: строка
// появляется только в start, поэтому данные убранной (✕, отмена) или кончившейся операции ничего не меняют
internal object FileJobProgresses {
    private val states = MutableStateFlow<List<FileJobState>>(emptyList())

    // Что на островке сейчас, по времени (shownAt). Без подписчика (главный экран не виден) не считается; 5 с — чтобы
    // поворот экрана не начинал с пустого
    @OptIn(ExperimentalCoroutinesApi::class)
    val shown: StateFlow<List<FileJobProgress>> = states
        .transformLatest { states ->
            do {
                val shown = states.shownAt(SystemClock.uptimeMillis())
                emit(shown.progresses)
                shown.changeMillis?.let { delay(it - SystemClock.uptimeMillis()) }
            } while (shown.changeMillis != null)
        }
        .stateIn(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
            initialValue = emptyList(),
        )

    // Идущая операция; null — кончилась или остановлена. Не из shown: та без подписчика забывает строки
    fun running(id: Int): Flow<FileJobProgress?> = states.map { it.findRunning(id)?.progress }.distinctUntilChanged()

    fun findRunning(id: Int): FileJobProgress? = states.value.findRunning(id)?.progress

    fun start(id: Int, title: String, showDelayMillis: Long, stopQuestion: FileJobStopQuestion?) {
        val nowMillis = SystemClock.uptimeMillis()
        val progress =
            FileJobProgress(id = id, title = title, fraction = null, text = null, stopQuestion = stopQuestion)
        val state = FileJobState(progress, startMillis = nowMillis, showDelayMillis = showDelayMillis)

        states.update { states -> states.filterNot { it.isOver(nowMillis) } + state }
    }

    fun update(id: Int, transform: (FileJobProgress) -> FileJobProgress) {
        val nowMillis = SystemClock.uptimeMillis()
        updateRunning(id) { it.updatedTo(transform(it.progress), nowMillis) }
    }

    // transform ставит result
    fun finish(id: Int, transform: (FileJobProgress) -> FileJobProgress) {
        val nowMillis = SystemClock.uptimeMillis()
        updateRunning(id) { it.copy(progress = transform(it.progress), endMillis = nowMillis) }
    }

    // Строка без операции, сразу с result: остаётся, пока не уберут
    fun keep(progress: FileJobProgress) {
        val nowMillis = SystemClock.uptimeMillis()
        states.update { it + FileJobState(progress, startMillis = nowMillis, endMillis = nowMillis) }
    }

    fun findUnsent(id: Int): FileJobResult.Unsent? = states.value.findUnsent(id)

    fun isUnsent(id: Int): Flow<Boolean> = states.map { it.findUnsent(id) != null }.distinctUntilChanged()

    // Такую же операцию запустили снова
    fun repeat(id: Int) {
        val nowMillis = SystemClock.uptimeMillis()
        updateRunning(id) { it.repeatedAt(nowMillis) }
    }

    fun remove(id: Int) = states.update { states -> states.filterNot { it.progress.id == id } }

    // Операция кончилась без finish — отменена
    fun removeRunning(id: Int) =
        states.update { states -> states.filterNot { it.progress.id == id && it.endMillis == null } }

    private fun List<FileJobState>.findRunning(id: Int): FileJobState? =
        find { it.progress.id == id && it.endMillis == null }

    private fun List<FileJobState>.findUnsent(id: Int): FileJobResult.Unsent? =
        find { it.progress.id == id }?.progress?.result as? FileJobResult.Unsent

    private fun updateRunning(id: Int, transform: (FileJobState) -> FileJobState) =
        states.update { states ->
            states.map { if (it.progress.id == id && it.endMillis == null) transform(it) else it }
        }
}
