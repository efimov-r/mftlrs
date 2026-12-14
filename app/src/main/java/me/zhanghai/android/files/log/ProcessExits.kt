/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal const val PROCESS_EXIT_TAG = "ProcessExit"

private val log = Logger(PROCESS_EXIT_TAG)
private val part = JournalPart("причины завершения")

private const val PREFERENCES_NAME = "journal"
private const val KEY_LAST_EXIT_MILLIS = "last_exit_millis"
private const val MAX_EXITS = 10
private const val MAX_TRACE_BYTES = 4_000_000L
private const val IMPORTANCE_TOP_SLEEPING = 325 // RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING, устарел

private val TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
private val TRACE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

// Почему завершались прошлые процессы приложения (ApplicationExitInfo, Android 11+): падение, ANR (стеки всех потоков —
// отдельным файлом рядом с журналом), нативное падение, выгрузка по памяти. Каждый — один раз: время последнего
// записанного — в своих настройках. Блокирующий: в фоне
internal fun logPreviousProcessExits(context: Context) {
    part.guard { logNewProcessExits(context) }
}

private fun logNewProcessExits(context: Context) {
    val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    val lastMillis = preferences.getLong(KEY_LAST_EXIT_MILLIS, 0L)
    val activityManager = context.getSystemService(ActivityManager::class.java)
    val allExits = try {
        activityManager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS)
    } catch (e: RuntimeException) {
        log.w(e) { "Не прочитать причины завершения прошлых процессов" }
        return
    }
    // Свои процессы; изолированные процессы WebView под тем же uid — не наши
    val packageName = context.packageName
    val exits = allExits
        .filter { it.timestamp > lastMillis }
        .filter { it.processName == packageName || it.processName.startsWith("$packageName:") }
        .sortedBy { it.timestamp }
    if (exits.isEmpty()) return

    for (exit in exits) {
        logExit(exit)
    }
    preferences.edit { putLong(KEY_LAST_EXIT_MILLIS, exits.last().timestamp) }
}

private fun logExit(exit: ApplicationExitInfo) {
    val zone = ZoneId.systemDefault()
    val time = TIME_FORMAT.format(Instant.ofEpochMilli(exit.timestamp).atZone(zone))
    val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR) saveAnrTrace(exit, zone) else null
    val memory = if (exit.pss > 0) ", память ${exit.pss / 1024} МБ" else ""
    val text = buildString {
        append("Прошлый процесс ${exit.pid} (${exit.processName}) завершён $time: ${reasonName(exit)}, ")
        append("${importanceName(exit.importance)}$memory")
        exit.description?.let { append(", «$it»") }
        trace?.let { append(", стеки потоков — ${it.name}") }
    }
    if (isProblem(exit)) log.w { text } else log.i { text }
}

private fun isProblem(exit: ApplicationExitInfo): Boolean = when (exit.reason) {
    ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true
    // Выгрузили, пока был на экране
    ApplicationExitInfo.REASON_LOW_MEMORY -> exit.importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE
    else -> false
}

private fun reasonName(exit: ApplicationExitInfo): String = when (exit.reason) {
    ApplicationExitInfo.REASON_EXIT_SELF -> "сам, код ${exit.status}"
    ApplicationExitInfo.REASON_SIGNALED -> "сигнал ${exit.status}"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "выгружен: мало памяти"
    ApplicationExitInfo.REASON_CRASH -> "падение"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "нативное падение, сигнал ${exit.status}"
    ApplicationExitInfo.REASON_ANR -> "ANR"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "ошибка запуска"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "сменились разрешения"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "слишком много ресурсов"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "остановлен пользователем или adb"
    ApplicationExitInfo.REASON_USER_STOPPED -> "пользователь системы остановлен"
    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "умер процесс, от которого зависит"
    ApplicationExitInfo.REASON_OTHER -> "система"
    ApplicationExitInfo.REASON_FREEZER -> "заморожен и выгружен"
    ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "сменилось состояние пакета"
    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "обновление приложения"
    else -> "причина ${exit.reason}"
}

private fun importanceName(importance: Int): String = when {
    importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "на экране"
    importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "служба на переднем плане"
    importance <= RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "виден"
    importance <= RunningAppProcessInfo.IMPORTANCE_SERVICE -> "служба"
    importance == IMPORTANCE_TOP_SLEEPING -> "на экране, экран выключен"
    else -> "в фоне"
}

// Стеки всех потоков в момент ANR — текстом от системы; файл рядом с журналом, удаляется вместе со старыми журналами
private fun saveAnrTrace(exit: ApplicationExitInfo, zone: ZoneId): File? {
    val directory = Journal.directory() ?: return null
    val name = "anr-" + TRACE_TIME_FORMAT.format(Instant.ofEpochMilli(exit.timestamp).atZone(zone)) + ".txt"
    val file = File(directory, name)
    return try {
        val input = exit.traceInputStream ?: return null
        input.use { stream ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (total < MAX_TRACE_BYTES) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
            }
        }
        file
    } catch (e: IOException) {
        log.w(e) { "Не сохранить стеки ANR в $name" }
        null
    }
}
