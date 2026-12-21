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
