/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.content.Context
import android.util.Log
import me.zhanghai.android.files.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.Writer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

// Файлы журнала — в своём потоке: строки копятся в очереди, пишутся пачкой и сразу сбрасываются на диск. Папка —
// Android/data/<пакет>/files/logs (adb pull забирает и у release), файл на день; старые удаляются при открытии файла дня
internal class JournalWriter(private val context: Context) {
    private sealed interface Item

    private class Line(val entry: JournalEntry) : Item

    // Последние события из памяти (release) — блоком в файл дня, когда случился сбой
    private class Dump(val reason: String, val entries: List<JournalEntry>, val wallMillis: Long) : Item

    private val queue = LinkedBlockingQueue<Item>()
    private val lock = Any()

    private var directory: File? = null
    private var isDirectoryResolved = false
    private var day: LocalDate? = null
    private var out: Writer? = null
    private var dayChars = 0L
    private var isDayFull = false
    private var failures = 0

    fun start() {
        thread(name = "mftlrs-journal", isDaemon = true) {
            while (true) {
                val item = queue.take()
                synchronized(lock) {
                    writeItem(item)
                    drain()
                }
            }
        }
    }

    fun add(entry: JournalEntry) {
        queue.offer(Line(entry))
    }

    fun addDump(reason: String, entries: List<JournalEntry>) {
        queue.offer(Dump(reason, entries, System.currentTimeMillis()))
    }

    // Сейчас, в вызывающем потоке: при падении процесс завершится раньше, чем поток журнала дойдёт до очереди
    fun flush() {
        synchronized(lock) { drain() }
    }

    // Для стеков ANR: папка создаётся при первом обращении
    fun directory(): File? = synchronized(lock) { resolveDirectory() }

    private fun drain() {
        while (true) {
            writeItem(queue.poll() ?: break)
        }
        try {
            out?.flush()
        } catch (e: IOException) {
            onError(e)
        }
    }

    private fun writeItem(item: Item) {
        if (failures >= MAX_FAILURES) return
        try {
            val zone = ZoneId.systemDefault()
            when (item) {
                is Line -> write(item.entry.wallMillis, item.entry.level, formatJournalLine(item.entry, zone))
                is Dump -> {
                    write(item.wallMillis, LogLevel.DEBUG, "----- перед «${item.reason}»: последние события -----")
                    item.entries.forEach { write(item.wallMillis, it.level, formatJournalLine(it, zone)) }
                    write(item.wallMillis, LogLevel.DEBUG, "----- конец последних событий -----")
                }
            }
            failures = 0
        } catch (e: IOException) {
            onError(e)
        }
    }

    private fun write(wallMillis: Long, level: LogLevel, text: String) {
        val out = writerOf(wallMillis) ?: return
        if (isDayFull && level < LogLevel.ERROR) return

        out.write(text)
        out.write("\n")
        dayChars += text.length + 1
        if (!isDayFull && dayChars > MAX_DAY_CHARS) {
            isDayFull = true
            out.write("----- журнал за день больше $MAX_DAY_CHARS знаков: дальше только ошибки -----\n")
        }
    }

    private fun writerOf(wallMillis: Long): Writer? {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(wallMillis).atZone(zone).toLocalDate()
        out?.let { if (date == day) return it }

        closeFile()
        val directory = resolveDirectory() ?: return null
        val file = File(directory, journalFileName(date))
        dayChars = file.length() // байты, а не знаки: с запасом
        isDayFull = dayChars > MAX_DAY_CHARS
        day = date
        deleteOldFiles(directory, date, zone)
        return FileOutputStream(file, true).bufferedWriter().also { out = it }
    }

    private fun resolveDirectory(): File? {
        if (isDirectoryResolved) return directory
        isDirectoryResolved = true
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        val directory = File(root, DIRECTORY_NAME)
        this.directory = directory.takeIf { it.isDirectory || it.mkdirs() }
        if (this.directory == null) Log.w(TAG, "Не создать папку журнала $directory")
        return this.directory
    }

    private fun deleteOldFiles(directory: File, today: LocalDate, zone: ZoneId) {
        val files = directory.listFiles()?.filter { it.isFile } ?: return
        val infos = files.map { JournalFile(it.name, it.length(), it.lastModified()) }
        val names = journalFilesToDelete(infos, today, zone, KEEP_DAYS, MAX_TOTAL_BYTES).mapTo(mutableSetOf()) { it.name }
        files.filter { it.name in names }.forEach { it.delete() }
    }

    private fun closeFile() {
        try {
            out?.close()
        } catch (e: IOException) {
            Log.w(TAG, "Не закрыть файл журнала", e)
        }
        out = null
        day = null
    }

    // Файл открывается заново со следующей строкой; несколько ошибок подряд — запись в файл прекращается до перезапуска
    private fun onError(e: IOException) {
        failures++
        Log.w(TAG, "Не записать журнал (ошибка $failures из $MAX_FAILURES)", e)
        closeFile()
    }

    companion object {
        private const val TAG = "Journal"
        private const val DIRECTORY_NAME = "logs"
        private const val KEEP_DAYS = 14
        private const val MAX_FAILURES = 3
        // debug пишет всё: пределы больше
        private val MAX_TOTAL_BYTES = if (BuildConfig.DEBUG) 100_000_000L else 30_000_000L
        private val MAX_DAY_CHARS = if (BuildConfig.DEBUG) 30_000_000L else 5_000_000L
    }
}
