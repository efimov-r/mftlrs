/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import java.util.concurrent.ConcurrentHashMap

// Общее для мостов логов библиотек (Slf4jJournal, JulJournal): тег по имени логгера, ограничение строк на тег, пароль FTP.
// Строки библиотек — не «действие» для Journal.lastEvent (тег с LIBRARY_TAG_PREFIX)

const val LIBRARY_TAG_PREFIX = "Lib."

private const val LINES_PER_WINDOW = 30
private const val WINDOW_MILLIS = 60_000L

private val FTP_PASSWORD = Regex("""(?i)\bPASS\s+\S+""")

private val limiters = ConcurrentHashMap<String, LineLimiter>()

// Тег по пакету логгера: smbj и его протоколы, sshj, jCIFS, FtpServer, MINA, dav4jvm, OkHttp, Okio, Guava
fun libraryTag(loggerName: String): String = LIBRARY_TAG_PREFIX + when {
    loggerName.startsWith("net.schmizz.") || loggerName.startsWith("com.hierynomus.sshj.") -> "sshj"
    loggerName.startsWith("com.hierynomus.") -> "smbj"
    loggerName.startsWith("jcifs.") -> "jcifs"
    loggerName.startsWith("org.apache.ftpserver.") -> "ftpserver"
    loggerName.startsWith("org.apache.mina.") -> "mina"
    loggerName.startsWith("com.rapid7.") -> "dcerpc"
    loggerName.startsWith("at.bitfire.dav4jvm") -> "dav4jvm"
    loggerName.startsWith("okhttp3.") -> "okhttp"
    loggerName.startsWith("okio.") -> "okio"
    loggerName.startsWith("com.google.common.") -> "guava"
    else -> "other"
}

// Пароль после команды FTP PASS — звёздочками: на случай, если FtpServer или MINA запишут команду как есть
fun hideFtpPassword(text: String): String =
    if (!text.contains("PASS", ignoreCase = true)) text else FTP_PASSWORD.replace(text, "PASS ***")

// Строка библиотеки — в журнал, не чаще LINES_PER_WINDOW за WINDOW_MILLIS на тег: библиотека может писать в цикле.
// Пропущенное — числом в следующей пропущенной строке. Вызывать внутри JournalPart.guard моста
internal fun writeLibraryLine(tag: String, level: LogLevel, text: String, throwable: Throwable?) {
    val limiter = limiters.getOrPut(tag) { LineLimiter(LINES_PER_WINDOW, WINDOW_MILLIS) }
    val skipped = limiter.allow(System.nanoTime() / 1_000_000) ?: return
    val message = hideFtpPassword(text) + if (skipped > 0) " (перед этим пропущено строк: $skipped)" else ""
    Journal.write(level, tag, message, throwable)
}

// Не больше maxLines за окно windowMillis: allow — null, если строку пропустить, иначе сколько пропущено до неё
class LineLimiter(private val maxLines: Int, private val windowMillis: Long) {
    private var windowStartMillis = Long.MIN_VALUE
    private var lines = 0
    private var skipped = 0

    @Synchronized
    fun allow(nowMillis: Long): Int? {
        if (windowStartMillis == Long.MIN_VALUE || nowMillis - windowStartMillis >= windowMillis) {
            windowStartMillis = nowMillis
            lines = 0
        }
        if (lines >= maxLines) {
            skipped++
            return null
        }
        lines++
        val skippedBefore = skipped
        skipped = 0
        return skippedBefore
    }
}
