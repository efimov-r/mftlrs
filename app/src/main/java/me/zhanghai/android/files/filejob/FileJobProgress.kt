/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

// Строка операции на островке главного экрана — снимок того, что в её уведомлении: заголовок, доля, цифры
data class FileJobProgress(
    val id: Int,
    val title: String,
    val fraction: Float?, // 0…1; null — бегущая полоса (подготовка: файлы ещё считаются)
    val text: String?, // цифры; у ошибки — причина
    val result: FileJobResult? = null, // null — идёт
    val repeatMillis: Long = 0L, // uptime последней попытки запустить такую же: вспышка и «Уже идёт»
)

sealed interface FileJobResult {
    // skippedCount — сколько пропущено по ответу в окне ошибки или конфликта
    data class Done(val skippedCount: Int) : FileJobResult

    // Остановилась ошибкой: title — что не удалось, text — почему
    data object Failed : FileJobResult
}

internal const val JOB_SHOW_DELAY_MILLIS = 500L // операция быстрее — строки нет вовсе
internal const val OPEN_SHOW_DELAY_MILLIS = 200L // открытие из архива: его ждут
private const val DONE_MILLIS = 1000L // «Готово», потом строка уходит сама

// Строка операции и её время (uptime). Отменённой операции здесь нет: она уходит сразу
internal data class FileJobState(
    val progress: FileJobProgress,
    val startMillis: Long,
    val endMillis: Long? = null, // null — идёт
    val showDelayMillis: Long = JOB_SHOW_DELAY_MILLIS,
) {
    // Ошибка и пропуски ждут ✕, и у быстрой операции тоже
    private val isKept: Boolean
        get() = when (val result = progress.result) {
            is FileJobResult.Done -> result.skippedCount > 0
            FileJobResult.Failed -> true
            null -> false
        }

    val showMillis: Long
        get() {
            val delayedMillis = startMillis + showDelayMillis
            return if (endMillis != null && isKept) minOf(delayedMillis, endMillis) else delayedMillis
        }

    // null — пока не уберут
    val hideMillis: Long?
        get() = when {
            endMillis == null || isKept -> null
            endMillis < showMillis -> endMillis // не успела появиться
            else -> endMillis + DONE_MILLIS
        }

    fun isOver(nowMillis: Long): Boolean = hideMillis.let { it != null && nowMillis >= it }

    // Строки ещё нет на островке или операция только началась (строка открытия из архива видна уже через 0,2 с) — без
    // ответа: это случайный второй тап, сообщение о нём лишнее
    fun repeatedAt(nowMillis: Long): FileJobState =
        if (nowMillis >= maxOf(showMillis, startMillis + JOB_SHOW_DELAY_MILLIS)) {
            copy(progress = progress.copy(repeatMillis = nowMillis))
        } else {
            this
        }
}

// Строки островка сейчас; changeMillis — когда их набор сменится сам, без новых данных (null — не сменится)
internal data class ShownFileJobs(val progresses: List<FileJobProgress>, val changeMillis: Long?)

// Порядок — по появлению, а не по началу операций: появившаяся строка места не меняет
internal fun List<FileJobState>.shownAt(nowMillis: Long): ShownFileJobs {
    val states = filterNot { it.isOver(nowMillis) }

    return ShownFileJobs(
        progresses = states
            .filter { nowMillis >= it.showMillis }
            .sortedBy { it.showMillis }
            .map { it.progress },
        changeMillis = states
            .mapNotNull { if (nowMillis < it.showMillis) it.showMillis else it.hideMillis }
            .minOrNull(),
    )
}
