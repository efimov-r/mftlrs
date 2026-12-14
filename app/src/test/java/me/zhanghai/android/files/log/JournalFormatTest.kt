/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class JournalFormatTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun line() {
        val entry = JournalEntry(1_000L, 5L, "main", LogLevel.DEBUG, "FileList", "Переход: /sdcard", null)
        assertEquals("01-01 00:00:01.000 u5 main D FileList: Переход: /sdcard", formatJournalLine(entry, zone))
    }

    @Test
    fun lineWithStackTrace() {
        val error = IllegalStateException("smb://user:secret@host/share")
        val entry = JournalEntry(0L, 0L, "main", LogLevel.WARN, "FileList", "Ошибка", error)
        val lines = formatJournalLine(entry, zone).lines()
        assertEquals("01-01 00:00:00.000 u0 main W FileList: Ошибка", lines[0])
        assertEquals("java.lang.IllegalStateException: smb://user:***@host/share", lines[1])
    }

    @Test
    fun passwordInLinkIsHidden() {
        assertEquals("smb://user:***@host/share", hideJournalSecrets("smb://user:secret@host/share"))
        assertEquals("ftp://:***@host", hideJournalSecrets("ftp://:pass@host"))
    }

    @Test
    fun textWithoutPasswordIsKept() {
        assertEquals("sftp://user@host:22/x", hideJournalSecrets("sftp://user@host:22/x"))
        assertEquals("sftp://[::1]:22/x", hideJournalSecrets("sftp://[::1]:22/x"))
        assertEquals("почта a:b@c", hideJournalSecrets("почта a:b@c"))
    }

    @Test
    fun fileNameAndDate() {
        assertEquals("mftlrs-2026-12-14.log", journalFileName(today))
        assertEquals(today, journalFileDate("mftlrs-2026-12-14.log"))
        assertNull(journalFileDate("anr-2026-12-14-100000.txt"))
        assertNull(journalFileDate("mftlrs-вчера.log"))
    }

    @Test
    fun oldFilesAreDeleted() {
        val files = listOf(
            JournalFile("mftlrs-2026-11-30.log", 10, 0),
            JournalFile("mftlrs-2026-12-01.log", 10, 0), // 14-й день, остаётся
            JournalFile("mftlrs-2026-12-14.log", 10, 0),
            JournalFile("anr-old.txt", 10, millisOf(LocalDate.of(2026, 11, 1))),
            JournalFile("anr-new.txt", 10, millisOf(today)),
        )
        val deleted = journalFilesToDelete(files, today, zone, keepDays = 14, maxBytes = 1000).map { it.name }
        assertEquals(listOf("mftlrs-2026-11-30.log", "anr-old.txt"), deleted)
    }

    @Test
    fun oldestAreDeletedOverTotalSize() {
        val files = listOf(
            JournalFile("mftlrs-2026-12-14.log", 50, 0),
            JournalFile("mftlrs-2026-12-12.log", 30, 0),
            JournalFile("mftlrs-2026-12-13.log", 30, 0),
        )
        val deleted = journalFilesToDelete(files, today, zone, keepDays = 14, maxBytes = 85).map { it.name }
        assertEquals(listOf("mftlrs-2026-12-12.log"), deleted)
    }

    @Test
    fun todayIsKeptOverTotalSize() {
        val files = listOf(JournalFile("mftlrs-2026-12-14.log", 500, 0))
        assertEquals(emptyList<JournalFile>(), journalFilesToDelete(files, today, zone, keepDays = 14, maxBytes = 85))
    }

    private fun millisOf(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()
}
