/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal const val NAME_READ_INTERVAL_MILLIS = 60_000L

// Имена, за которыми надо идти в чужой процесс: get сразу отдаёт последнее известное, свежее читает в фоне — не чаще раза
// в NAME_READ_INTERVAL_MILLIS и не второй раз, пока нет ответа на первый. Не ответили или имени нет — остаётся известное
internal class BackgroundNames(
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long,
    load: () -> Map<String, String>,
    private val onChange: (key: String, name: String) -> Unit, // в потоке scope
) {
    private val names by lazy { ConcurrentHashMap(load()) }
    private val startMillis = ConcurrentHashMap<String, Long>() // когда спросили в последний раз
    private val reading: MutableSet<String> = ConcurrentHashMap.newKeySet() // ждём ответа

    val known: Map<String, String>
        get() = names.toMap()

    fun get(key: String, read: () -> String?): String? {
        if (canRead(key) && reading.add(key)) {
            startMillis[key] = nowMillis()
            scope.launch {
                try {
                    val name = read()
                    if (name != null && names.put(key, name) != name) onChange(key, name)
                } finally {
                    reading -= key
                }
            }
        }
        return names[key]
    }

    private fun canRead(key: String): Boolean =
        startMillis[key]?.let { nowMillis() - it >= NAME_READ_INTERVAL_MILLIS } ?: true

    // Забыть все, кроме usedKeys; возвращает забытые
    fun retain(usedKeys: Set<String>): Set<String> {
        val unusedKeys = names.keys - usedKeys
        names.keys.removeAll(unusedKeys)
        startMillis.keys.retainAll(usedKeys)
        return unusedKeys
    }
}
