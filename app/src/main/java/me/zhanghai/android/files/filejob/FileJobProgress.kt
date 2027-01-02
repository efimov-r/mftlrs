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
    val text: String?, // цифры и темп; у ошибки — причина
    val figures: String = "", // одни цифры: на паузе — вместо text, после её слова
    val result: FileJobResult? = null, // null — идёт
    val repeatMillis: Long = 0L, // uptime последней попытки запустить такую же: вспышка и «Уже идёт»
    val stopQuestion: FileJobStopQuestion? = null, // null — ✕ останавливает сразу
    val pause: FileJobPause? = null, // null — не на паузе; у строки островка — с задержкой (FileJobState.shownPauseAt)
    val doneCount: Int = 0, // готовых файлов…
    val fileCount: Int = 0, // …из скольких; 0 — ещё считаются
)

// Вопрос у ✕ (StopJobPage): что останется, если остановить, зависит от вида операции
data class FileJobStopQuestion(
    val kind: FileJobStopKind,
    val targetName: String? = null, // папка, где останутся готовые файлы: COPY, EXTRACT, MOVE
)

enum class FileJobStopKind {
    COPY,
    EXTRACT,
    MOVE,
    ARCHIVE,
    CHANGE, // права, владелец, группа, SELinux
}

sealed interface FileJobResult {
    // skippedCount — сколько пропущено по ответу в окне ошибки или конфликта
    data class Done(val skippedCount: Int) : FileJobResult

    // Остановилась ошибкой: title — что не удалось, text — почему
    data object Failed : FileJobResult

    // Не операция, а неотправленная копия файла (UnsentCopies): ждёт, отправить её ещё раз или удалить
    data class Unsent(
        val fileName: String,
        val isIncomplete: Boolean,
        val isOnServer: Boolean, // нет — в закрытой папке на этом же телефоне: «не отправлен» о нём не скажешь
    ) : FileJobResult
}

internal const val JOB_SHOW_DELAY_MILLIS = 500L // операция быстрее — строки нет вовсе
internal const val OPEN_SHOW_DELAY_MILLIS = 200L // открытие из архива: его ждут
private const val DONE_MILLIS = 1000L // «Готово», потом строка уходит сама
private const val PAUSING_SHOW_DELAY_MILLIS = 400L // «Приостанавливается…»: операция встала быстрее — его нет вовсе
private const val PAUSING_SHOW_MILLIS = 1000L // не меньше: иначе мигнуло бы

// Строка операции и её время (uptime). Отменённой операции здесь нет: она уходит сразу
internal data class FileJobState(
    val progress: FileJobProgress,
    val startMillis: Long,
    val endMillis: Long? = null, // null — идёт
    val showDelayMillis: Long = JOB_SHOW_DELAY_MILLIS,
    val pauseMillis: Long = 0L, // когда попросили встать на паузу…
    val pausedMillis: Long = 0L, // …и когда встала; есть смысл, только пока progress.pause не null
) {
    // Ошибка и пропуски ждут ✕, и у быстрой операции тоже
    private val isKept: Boolean
        get() = when (val result = progress.result) {
            is FileJobResult.Done -> result.skippedCount > 0
            FileJobResult.Failed, is FileJobResult.Unsent -> true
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

    private val pausingShowMillis: Long
        get() = pauseMillis + PAUSING_SHOW_DELAY_MILLIS

    // Встала, когда «Приостанавливается…» уже показано
    private val isPausedLate: Boolean
        get() = pausedMillis >= pausingShowMillis

    // Новые данные операции
    fun updatedTo(progress: FileJobProgress, nowMillis: Long): FileJobState {
        val oldPause = this.progress.pause
        val newPause = progress.pause
        return copy(
            progress = progress,
            pauseMillis = if (oldPause == null && newPause != null) nowMillis else pauseMillis,
            pausedMillis = if (oldPause != newPause && newPause == FileJobPause.PAUSED) nowMillis else pausedMillis,
        )
    }

    // Что о паузе написано на островке. Обычно операция встаёт за 0,2 с — сразу «Приостановлено»; не успела за 0,4 с —
    // «Приостанавливается…», и не меньше 1 с, даже если она тем временем встала. «Продолжить» убирает и то и другое сразу
    fun shownPauseAt(nowMillis: Long): FileJobPause? =
        when (progress.pause.takeIf { endMillis == null }) {
            null -> null
            FileJobPause.PAUSING -> FileJobPause.PAUSING.takeIf { nowMillis >= pausingShowMillis }
            FileJobPause.PAUSED ->
                if (isPausedLate && nowMillis < pausingShowMillis + PAUSING_SHOW_MILLIS) {
                    FileJobPause.PAUSING
                } else {
                    FileJobPause.PAUSED
                }
        }

    // Когда shownPauseAt сменится сам, без новых данных; null — не сменится
    fun pauseChangeMillis(nowMillis: Long): Long? =
        when (progress.pause.takeIf { endMillis == null }) {
            null -> null
            FileJobPause.PAUSING -> pausingShowMillis
            FileJobPause.PAUSED -> if (isPausedLate) pausingShowMillis + PAUSING_SHOW_MILLIS else null
        }?.takeIf { it > nowMillis }

    // Строки ещё нет на островке или операция только началась (строка открытия из архива видна уже через 0,2 с) — без
    // ответа: это случайный второй тап, сообщение о нём лишнее
    fun repeatedAt(nowMillis: Long): FileJobState =
        if (nowMillis >= maxOf(showMillis, startMillis + JOB_SHOW_DELAY_MILLIS)) {
            copy(progress = progress.copy(repeatMillis = nowMillis))
        } else {
            this
        }
}

// Строки островка сейчас; changeMillis — когда их набор или слово паузы сменится само, без новых данных (null — не
// сменится)
internal data class ShownFileJobs(val progresses: List<FileJobProgress>, val changeMillis: Long?)

// Порядок — по появлению, а не по началу операций: появившаяся строка места не меняет
internal fun List<FileJobState>.shownAt(nowMillis: Long): ShownFileJobs {
    val states = filterNot { it.isOver(nowMillis) }

    return ShownFileJobs(
        progresses = states
            .filter { nowMillis >= it.showMillis }
            .sortedBy { it.showMillis }
            .map { it.progress.copy(pause = it.shownPauseAt(nowMillis)) },
        changeMillis = states
            .flatMap {
                listOfNotNull(
                    if (nowMillis < it.showMillis) it.showMillis else it.hideMillis,
                    it.pauseChangeMillis(nowMillis),
                )
            }
            .minOrNull(),
    )
}
