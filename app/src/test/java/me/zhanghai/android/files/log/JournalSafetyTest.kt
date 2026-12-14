/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import org.junit.Test

// Журнал не бросает исключений вызывающему. В JVM android.util.Log и SystemClock — заглушки, которые бросают: это и есть
// сбой журнала
class JournalSafetyTest {
    private val log = Logger("Test")

    @Test
    fun brokenJournalDoesNotThrow() {
        log.v { "v" }
        log.d { "d" }
        log.i { "i" }
        log.w(IllegalStateException("причина")) { "w" }
        log.e { "e" }
    }

    @Test
    fun brokenMessageDoesNotThrow() {
        log.i { error("строка не собралась") }
        log.w { throw OutOfMemoryError("тест") }
    }
}
