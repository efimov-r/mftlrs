/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.slf4j.LoggerFactory
import org.slf4j.helpers.NOPLogger

class LibraryLogTest {
    @Test
    fun tagByLoggerName() {
        assertEquals("Lib.smbj", libraryTag("com.hierynomus.smbj.connection.Connection"))
        assertEquals("Lib.smbj", libraryTag("com.hierynomus.mssmb2.SMB2Packet"))
        assertEquals("Lib.sshj", libraryTag("net.schmizz.sshj.transport.TransportImpl"))
        assertEquals("Lib.sshj", libraryTag("com.hierynomus.sshj.transport.IdentificationStringParser"))
        assertEquals("Lib.jcifs", libraryTag("jcifs.netbios.NameServiceClientImpl"))
        assertEquals("Lib.ftpserver", libraryTag("org.apache.ftpserver.impl.DefaultFtpHandler"))
        assertEquals("Lib.mina", libraryTag("org.apache.mina.filter.logging.LoggingFilter"))
        assertEquals("Lib.dav4jvm", libraryTag("at.bitfire.dav4jvm.PropertyRegistry"))
        assertEquals("Lib.okhttp", libraryTag("okhttp3.OkHttpClient"))
        assertEquals("Lib.other", libraryTag(""))
    }

    @Test
    fun ftpPasswordIsHidden() {
        assertEquals("RECEIVED: PASS ***", hideFtpPassword("RECEIVED: PASS secret"))
        assertEquals("pass ***", hideFtpPassword("pass secret").lowercase())
        assertEquals("PASSWORD required", hideFtpPassword("PASSWORD required"))
    }

    @Test
    fun limiterCountsSkippedLines() {
        val limiter = LineLimiter(maxLines = 2, windowMillis = 1000)
        assertEquals(0, limiter.allow(0))
        assertEquals(0, limiter.allow(10))
        assertNull(limiter.allow(20))
        assertNull(limiter.allow(30))
        assertEquals(2, limiter.allow(1000)) // новое окно: пропущенные — числом в первой строке
        assertEquals(0, limiter.allow(1001))
    }

    // slf4j находит поставщика журнала (не NOP, как было со slf4j-android 1.7)
    @Test
    fun slf4jUsesJournalProvider() {
        val logger = LoggerFactory.getLogger("com.hierynomus.smbj.Test")
        assertFalse(logger is NOPLogger)
        assertTrue(logger.isWarnEnabled)
        assertFalse(logger.isTraceEnabled)
    }

    // В JVM журнал сломан (заглушки android.util.Log): мосты не бросают вызывающей библиотеке
    @Test
    fun bridgesDoNotThrow() {
        val logger = LoggerFactory.getLogger("jcifs.Test")
        logger.warn("Адрес {} не ответил", "10.0.0.1")
        logger.error("Ошибка", IllegalStateException("причина"))
        logger.info("{} {", null as Any?)
        logger.debug("не пишется")

        JulJournal.install()
        java.util.logging.Logger.getLogger("at.bitfire.dav4jvm.Test").warning("Ответ не разобран")
        java.util.logging.Logger.getLogger("okhttp3.Test").severe("Соединение утекло")
    }
}
