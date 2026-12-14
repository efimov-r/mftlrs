/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import me.zhanghai.android.files.BuildConfig
import org.slf4j.ILoggerFactory
import org.slf4j.IMarkerFactory
import org.slf4j.Marker
import org.slf4j.event.Level
import org.slf4j.helpers.BasicMarkerFactory
import org.slf4j.helpers.LegacyAbstractLogger
import org.slf4j.helpers.MessageFormatter
import org.slf4j.helpers.NOPLogger
import org.slf4j.helpers.NOPMDCAdapter
import org.slf4j.spi.MDCAdapter
import org.slf4j.spi.SLF4JServiceProvider
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.Logger as Slf4jLogger

private val part = JournalPart("мост slf4j")

// Библиотеки, у которых в debug пишется и DEBUG: включать, когда разбираем одну (например, setOf("Lib.sshj")) — у smbj
// и sshj это строка почти на каждый пакет
private val DEBUG_LIBRARY_TAGS = emptySet<String>()

// Логи библиотек через slf4j 2 (smbj, sshj, jCIFS, FtpServer, MINA) — в журнал. Поставщика находит сам slf4j по
// META-INF/services. Уровни: ERROR, WARN — e, w в обеих сборках; INFO — d, только debug; DEBUG — v, только debug и
// библиотеки из DEBUG_LIBRARY_TAGS; TRACE — никогда. На «включён ли уровень» библиотека получает «нет» — строку не
// собирает. Сломался мост — все уровни выключены, библиотеки работают как без логов (JournalPart)
class Slf4jJournalProvider : SLF4JServiceProvider {
    private val loggerFactory = JournalLoggerFactory()
    private val markerFactory = BasicMarkerFactory()
    private val mdcAdapter = NOPMDCAdapter()

    override fun getLoggerFactory(): ILoggerFactory = loggerFactory

    override fun getMarkerFactory(): IMarkerFactory = markerFactory

    override fun getMDCAdapter(): MDCAdapter = mdcAdapter

    override fun getRequestedApiVersion(): String = "2.0.99"

    override fun initialize() {}
}

private class JournalLoggerFactory : ILoggerFactory {
    private val loggers = ConcurrentHashMap<String, Slf4jLogger>()

    // Логгеры библиотеки создают в статической инициализации классов: ошибка здесь уронила бы класс библиотеки
    override fun getLogger(name: String): Slf4jLogger =
        try {
            loggers.getOrPut(name) { LibraryLogger(name) }
        } catch (e: Throwable) {
            part.fail(e)
            NOPLogger.NOP_LOGGER
        }
}

private class LibraryLogger(name: String) : LegacyAbstractLogger() {
    private val tag = libraryTag(name)
    private val className = name.substringAfterLast('.')
    private val isDebugLibrary = tag in DEBUG_LIBRARY_TAGS

    init {
        this.name = name
    }

    override fun isTraceEnabled(): Boolean = false

    override fun isDebugEnabled(): Boolean = BuildConfig.DEBUG && isDebugLibrary && !part.isFailed

    override fun isInfoEnabled(): Boolean = BuildConfig.DEBUG && !part.isFailed

    override fun isWarnEnabled(): Boolean = !part.isFailed

    override fun isErrorEnabled(): Boolean = !part.isFailed

    override fun getFullyQualifiedCallerName(): String? = null

    override fun handleNormalizedLoggingCall(
        level: Level,
        marker: Marker?,
        messagePattern: String?,
        arguments: Array<out Any?>?,
        throwable: Throwable?,
    ) {
        part.guard {
            val logLevel = when (level) {
                Level.ERROR -> LogLevel.ERROR
                Level.WARN -> LogLevel.WARN
                Level.INFO -> LogLevel.DEBUG
                Level.DEBUG -> LogLevel.VERBOSE
                Level.TRACE -> return
            }
            val text = MessageFormatter.basicArrayFormat(messagePattern, arguments).orEmpty()
            writeLibraryLine(tag, logLevel, "$className: $text", throwable)
        }
    }
}
