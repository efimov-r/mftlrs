/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import me.zhanghai.android.files.BuildConfig
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.logging.SimpleFormatter

private val part = JournalPart("мост java.util.logging")

// Логи библиотек через java.util.logging (dav4jvm, OkHttp, Okio, Guava) — в журнал вместо стандартного обработчика
// Android: иначе строки шли бы в logcat дважды. Уровни: SEVERE, WARNING — e, w в обеих сборках; INFO — d, только debug;
// ниже — нет. Корневой логгер — WARNING в release, INFO в debug: ниже библиотеки строку не собирают. Сломался мост —
// строки не пишутся, библиотеки работают как без логов (JournalPart). Логгеры с useParentHandlers = false (часть OkHttp
// на Android пишет в logcat сама) сюда не доходят
internal object JulJournal {
    fun install() {
        part.guard {
            val root = Logger.getLogger("")
            root.handlers.forEach { root.removeHandler(it) }
            root.addHandler(JournalHandler)
            root.level = if (BuildConfig.DEBUG) Level.INFO else Level.WARNING
        }
    }
}

private object JournalHandler : Handler() {
    private val messageFormatter = SimpleFormatter()

    override fun publish(record: LogRecord?) {
        part.guard {
            if (record == null) return
            val value = record.level.intValue()
            val level = when {
                value >= Level.SEVERE.intValue() -> LogLevel.ERROR
                value >= Level.WARNING.intValue() -> LogLevel.WARN
                value >= Level.INFO.intValue() && BuildConfig.DEBUG -> LogLevel.DEBUG
                else -> return
            }
            val name = record.loggerName.orEmpty()
            val text = messageFormatter.formatMessage(record).orEmpty()
            writeLibraryLine(libraryTag(name), level, "${name.substringAfterLast('.')}: $text", record.thrown)
        }
    }

    override fun flush() {}

    override fun close() {}
}
