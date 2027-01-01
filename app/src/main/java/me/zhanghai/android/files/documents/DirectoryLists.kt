/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.documents

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

// Что известно о папке сейчас. reading — ещё читается: files — прежний список или пусто, закончится — спросить снова
internal class DirectoryList<T>(
    val files: List<T>,
    val failure: Exception? = null,
    val reading: Job? = null,
)

// Столько ждём, прежде чем ответить «читается»: показать нечего — дольше, пустую папку системный выбор подписывает
// «Ничего нет»
private const val FIRST_READ_MILLIS = 2_000L
private const val REPEATED_READ_MILLIS = 500L
private const val FRESH_MILLIS = 3_000L // повторный вопрос о только что прочитанном — тот же ответ
private const val MAX_LISTS = 8

// Списки папок для системного выбора. Он ждёт ответа 20 с и дальше считает mftlrs зависшим, а сервер может молчать
// минуту — поэтому папка читается в фоне, а ответ — то, что уже есть. Одна папка разом два раза не читается
internal class DirectoryLists<T>(
    private val scope: CoroutineScope,
    private val firstReadMillis: Long = FIRST_READ_MILLIS,
    private val repeatedReadMillis: Long = REPEATED_READ_MILLIS,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private class Entry<T> {
        var list: DirectoryList<T>? = null
        var readTimeMillis = 0L
        var reading: Job? = null
    }

    // Последние спрошенные — в конце; доступ — под synchronized(entries), как и к полям Entry
    private val entries = object : LinkedHashMap<String, Entry<T>>(MAX_LISTS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<T>>): Boolean = size > MAX_LISTS
    }

    // Ждёт не дольше firstReadMillis
    fun get(documentId: String, read: suspend () -> List<T>): DirectoryList<T> {
        val entry: Entry<T>
        val reading: Job
        val waitMillis: Long
        synchronized(entries) {
            entry = entries.getOrPut(documentId) { Entry() }
            val list = entry.list
            if (entry.reading == null && list != null && now() - entry.readTimeMillis < FRESH_MILLIS) return list
            reading = entry.reading ?: scope.launch(start = CoroutineStart.LAZY) { load(entry, read) }
            entry.reading = reading
            waitMillis = if (list?.files.isNullOrEmpty()) firstReadMillis else repeatedReadMillis
        }

        runBlocking { withTimeoutOrNull(waitMillis) { reading.join() } }
        synchronized(entries) {
            val list = entry.list
            val currentReading = entry.reading
            if (currentReading == null && list != null) return list
            return DirectoryList(list?.files.orEmpty(), reading = currentReading ?: reading)
        }
    }

    private suspend fun load(entry: Entry<T>, read: suspend () -> List<T>) {
        val list = try {
            DirectoryList(read())
        } catch (e: Exception) { // и CancellationException: отменять здесь некому, это сбой библиотеки
            DirectoryList(emptyList(), failure = e)
        }
        synchronized(entries) {
            entry.list = list
            entry.readTimeMillis = now()
            entry.reading = null
        }
    }
}
