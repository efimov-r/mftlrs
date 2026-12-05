/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.Charset

// Все кодировки Java: имя (для настройки и FTP-сервера) и название для показа. Имена файлов в архивах, кодировка
// FTP-сервера. Charset.availableCharsets() создаёт все ~170 кодировок (на Android — конвертеры ICU), поэтому список
// собирается один раз на процесс и в фоне, а не в кадре
internal object Encodings {
    @Volatile
    var list: List<Pair<String, String>>? = null
        private set

    suspend fun load(): List<Pair<String, String>> =
        list ?: withContext(Dispatchers.Default) {
            Charset.availableCharsets().map { (name, charset) -> name to charset.displayName() }
        }.also { list = it }

    // Название одной кодировки — без сборки всего списка
    fun displayName(name: String): String = runCatching { Charset.forName(name).displayName() }.getOrDefault(name)
}
