/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.provider.common.newInputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Разделы «Контакты» (VCF — число карточек) и «Календарь» (ICS — события и задачи, первый и последний день событий)

internal object ContactsInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val count = file.path.newInputStream().bufferedReader().useLines { countVcards(it) }
        return listOf(field(R.string.file_properties_info_count, InfoText.Number(count.toLong())))
    }
}

internal object CalendarInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val stats = file.path.newInputStream().bufferedReader().useLines { parseIcs(it) }
        return buildList {
            addNumber(R.string.file_properties_info_events, stats.events.toLong())
            if (stats.tasks > 0) addNumber(R.string.file_properties_info_tasks, stats.tasks.toLong())
            stats.first?.let { this += field(R.string.file_properties_info_first, InfoText.Day(it)) }
            stats.last?.takeIf { it != stats.first }?.let { this += field(R.string.file_properties_info_last, InfoText.Day(it)) }
        }
    }
}

internal fun countVcards(lines: Sequence<String>): Int = lines.count { it.trim().equals("BEGIN:VCARD", true) }

internal data class CalendarStats(val events: Int, val tasks: Int, val first: LocalDate?, val last: LocalDate?)

// DTSTART события: «DTSTART:20240101T100000Z», «DTSTART;VALUE=DATE:20240101», «DTSTART;TZID=…:20240101T100000» —
// день из первых восьми цифр значения; DTSTART часовых поясов (вне VEVENT) не считается
internal fun parseIcs(lines: Sequence<String>): CalendarStats {
    var events = 0
    var tasks = 0
    var isInEvent = false
    var first: LocalDate? = null
    var last: LocalDate? = null
    for (rawLine in lines) {
        val line = rawLine.trim()
        when {
            line.equals("BEGIN:VEVENT", true) -> {
                events++
                isInEvent = true
            }
            line.equals("END:VEVENT", true) -> isInEvent = false
            line.equals("BEGIN:VTODO", true) -> tasks++
            isInEvent && line.startsWith("DTSTART", true) -> {
                val value = line.substringAfterLast(':')
                val date = try {
                    LocalDate.parse(value.take(8), DateTimeFormatter.BASIC_ISO_DATE)
                } catch (e: Exception) {
                    null
                }
                if (date != null) {
                    first = first?.let { minOf(it, date) } ?: date
                    last = last?.let { maxOf(it, date) } ?: date
                }
            }
        }
    }
    return CalendarStats(events, tasks, first, last)
}
