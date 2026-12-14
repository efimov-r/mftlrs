/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

// Запись журнала. Время — по часам (wallMillis) и с загрузки без сна (uptimeMillis): по нему сверять с
// dumpsys gfxinfo framestats
class JournalEntry(
    val wallMillis: Long,
    val uptimeMillis: Long,
    val thread: String,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val throwable: Throwable?,
)

const val JOURNAL_FILE_PREFIX = "mftlrs-"
const val JOURNAL_FILE_SUFFIX = ".log"

private val LINE_TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")
private val URL_PASSWORD = Regex("""(://[^/\s:@]*):[^/\s@]*@""")

// «12-14 10:00:01.123 u98765432 main D FileList: текст»; стек исключения — следующими строками
fun formatJournalLine(entry: JournalEntry, zone: ZoneId): String {
    val time = LINE_TIME_FORMAT.format(Instant.ofEpochMilli(entry.wallMillis).atZone(zone))
    val line = "$time u${entry.uptimeMillis} ${entry.thread} ${entry.level.letter} ${entry.tag}: ${entry.message}"
    val throwable = entry.throwable ?: return line
    return line + "\n" + hideJournalSecrets(throwable.stackTraceToString().trimEnd())
}

// Пароль в ссылке (smb://user:pass@host) — звёздочками: секретов в журнале нет
fun hideJournalSecrets(text: String): String =
    if ('@' !in text) text else URL_PASSWORD.replace(text, "\$1:***@")

fun journalFileName(date: LocalDate): String =
    JOURNAL_FILE_PREFIX + DateTimeFormatter.ISO_LOCAL_DATE.format(date) + JOURNAL_FILE_SUFFIX

// null — не дневной журнал (стеки ANR и др.)
fun journalFileDate(name: String): LocalDate? {
    if (!name.startsWith(JOURNAL_FILE_PREFIX) || !name.endsWith(JOURNAL_FILE_SUFFIX)) return null
    val date = name.substring(JOURNAL_FILE_PREFIX.length, name.length - JOURNAL_FILE_SUFFIX.length)
    return try {
        LocalDate.parse(date, DateTimeFormatter.ISO_LOCAL_DATE)
    } catch (e: DateTimeParseException) {
        null
    }
}

class JournalFile(val name: String, val bytes: Long, val modifiedMillis: Long)

// Что удалить из папки журнала: файлы старше keepDays дней (дневной — по дате в имени, остальные — по времени
// изменения), затем самые старые, пока всё вместе больше maxBytes. Журнал за сегодня не удаляется
fun journalFilesToDelete(
    files: List<JournalFile>,
    today: LocalDate,
    zone: ZoneId,
    keepDays: Int,
    maxBytes: Long,
): List<JournalFile> {
    fun dateOf(file: JournalFile): LocalDate =
        journalFileDate(file.name) ?: Instant.ofEpochMilli(file.modifiedMillis).atZone(zone).toLocalDate()

    val oldest = today.minusDays(keepDays - 1L)
    val (old, kept) = files.partition { dateOf(it) < oldest }
    val todayName = journalFileName(today)
    var total = kept.sumOf { it.bytes }
    val extra = mutableListOf<JournalFile>()
    for (file in kept.sortedWith(compareBy({ dateOf(it) }, { it.modifiedMillis }))) {
        if (total <= maxBytes) break
        if (file.name == todayName) continue
        extra += file
        total -= file.bytes
    }
    return old + extra
}
