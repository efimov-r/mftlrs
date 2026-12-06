/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Последние ответы серверов — для строки «Последний ответ 2 мин назад · 120 мс» на странице хранилища (владелец,
// 2026-12-06): только в памяти процесса, по Authority клиента. Ответ — любой удачный запрос; миллисекунды — только у
// коротких (атрибуты одного файла, без кеша): у списка папки и чтения файла время зависит от объёма, а не от сервера
object ServerResponses {
    private val _state = MutableStateFlow<Map<Any, ServerResponse>>(emptyMap())
    val state: StateFlow<Map<Any, ServerResponse>> = _state.asStateFlow()

    // Удачный запрос; responseMillis — время короткого запроса, null — запрос не короткий (прежнее время остаётся)
    fun record(authority: Any, responseMillis: Long? = null) {
        val timeMillis = System.currentTimeMillis()
        _state.update { responses ->
            val oldMillis = responses[authority]?.responseMillis
            responses + (authority to ServerResponse(timeMillis, responseMillis ?: oldMillis))
        }
    }

    // Короткий запрос: время от начала до ответа; ошибка — не ответ, ничего не записывается
    inline fun <R> recordShort(authority: Any, block: () -> R): R {
        val startMillis = SystemClock.elapsedRealtime()
        val result = block()
        record(authority, SystemClock.elapsedRealtime() - startMillis)
        return result
    }
}

// timeMillis — по часам системы (для «2 мин назад»)
data class ServerResponse(val timeMillis: Long, val responseMillis: Long?)

// Место на сервере или томе, байты
data class StorageSpace(val totalSpace: Long, val freeSpace: Long)

// Итог проверки соединения: путь — файл, а не папка; место (null — сервер не сообщает); время короткого запроса
data class ServerCheckResult(
    val isFile: Boolean,
    val space: StorageSpace? = null,
    val responseMillis: Long? = null,
)
