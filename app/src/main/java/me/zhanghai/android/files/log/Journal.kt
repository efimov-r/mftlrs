/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import java.io.File

// Журнал приложения (docs/ai/logging.md). Куда идёт строка:
// - debug: всё — в logcat и в файл;
// - release: I, W, E — в logcat и в файл; D — только в память (последние RECENT_SIZE), на диск — блоком перед ошибкой (E)
//   и по dumpRecent (падение, рассинхрон экрана, зависание, замёрзший кадр); V вырезан R8.
// Замеры при запуске: кадры (FrameJournal), сторож главного потока (MainThreadWatchdog), в debug — StrictMode.
// Без initialize (root-процесс) — только logcat. Пароли в ссылках прячутся (hideJournalSecrets)
object Journal {
    private const val RECENT_SIZE = 1000
    private const val LOGCAT_MAX_CHARS = 4000 // длиннее logcat обрезает

    private val log = Logger("Journal")

    @Volatile
    private var writer: JournalWriter? = null

    private val recentLock = Any()
    private val recent = arrayOfNulls<JournalEntry>(RECENT_SIZE)
    private var recentCount = 0L // всего попало в память
    private var dumpedCount = 0L // из них уже на диске

    // Теги замеров: их строки — не «действие» для lastEvent
    private val MEASURE_TAGS = setOf(FRAMES_TAG, MAIN_THREAD_TAG, STRICT_MODE_TAG, "Journal", "ProcessExit")

    // Последнее действие приложения (D или I не замеров) — «после чего» у долгого кадра и зависания
    @Volatile
    var lastEvent: String? = null
        private set

    // Первым при запуске процесса приложения (AppProvider): падения в остальной инициализации тоже попадут в файл
    @OptIn(DelicateCoroutinesApi::class)
    fun initialize(application: Application) {
        if (writer != null) return
        writer = JournalWriter(application).apply { start() }
        installCrashHandler()
        log.i { sessionHeader(application) }
        if (BuildConfig.DEBUG) StrictModeJournal.enable()
        FrameJournal.register(application)
        // После onCreate всех провайдеров: ProcessLifecycleOwner ставит свой
        Handler(Looper.getMainLooper()).post { observeProcessLifecycle() }
        GlobalScope.launch(Dispatchers.IO) { logPreviousProcessExits(application) }
    }

    fun write(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        val text = hideJournalSecrets(message)
        val isDebug = BuildConfig.DEBUG
        if (isDebug || level >= LogLevel.INFO) toLogcat(level, tag, text, throwable)
        if ((level == LogLevel.DEBUG || level == LogLevel.INFO) && tag !in MEASURE_TAGS) lastEvent = "$tag: $text"
        val entry = JournalEntry(
            wallMillis = System.currentTimeMillis(),
            uptimeMillis = SystemClock.uptimeMillis(),
            thread = Thread.currentThread().name,
            level = level,
            tag = tag,
            message = text,
            throwable = throwable,
        )
        if (isDebug) {
            writer?.add(entry)
            return
        }

        if (level < LogLevel.INFO) {
            remember(entry)
            return
        }
        if (level == LogLevel.ERROR) dumpRecent("ошибка, $tag")
        writer?.add(entry)
    }

    // release: последние D из памяти — в файл, перед строкой о сбое. Повторный вызов не пишет уже записанного
    fun dumpRecent(reason: String) {
        if (BuildConfig.DEBUG) return // в debug всё уже в файле
        val writer = writer ?: return
        val entries = synchronized(recentLock) {
            val from = maxOf(dumpedCount, recentCount - RECENT_SIZE)
            val list = (from until recentCount).map { recent[(it % RECENT_SIZE).toInt()]!! }
            dumpedCount = recentCount
            list
        }
        if (entries.isNotEmpty()) writer.addDump(reason, entries)
    }

    // Очередь — на диск сейчас, в этом потоке (падение)
    fun flush() {
        writer?.flush()
    }

    // Папка журнала — для стеков ANR; null — без initialize или нет доступа
    internal fun directory(): File? = writer?.directory()

    private fun remember(entry: JournalEntry) {
        synchronized(recentLock) {
            recent[(recentCount % RECENT_SIZE).toInt()] = entry
            recentCount++
        }
    }

    private fun toLogcat(level: LogLevel, tag: String, text: String, throwable: Throwable?) {
        val message = if (throwable == null) {
            text
        } else {
            text + "\n" + hideJournalSecrets(throwable.stackTraceToString())
        }
        message.chunked(LOGCAT_MAX_CHARS).forEach { Log.println(level.priority, tag, it) }
    }

    private fun sessionHeader(context: Context): String {
        val buildType = if (BuildConfig.DEBUG) "debug" else "release"
        val version = context.getString(R.string.app_version)
        val commit = context.getString(R.string.app_git_commit)
        return "===== Запуск: mftlrs $version $buildType, коммит $commit, ${Build.MANUFACTURER} ${Build.MODEL}, " +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), процесс ${Process.myPid()} ====="
    }

    // Приложение на экране и в фоне — границы сеансов в файле; сторож главного потока — только пока на экране
    private fun observeProcessLifecycle() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        log.i { "Приложение на экране" }
                        MainThreadWatchdog.setForeground(true)
                    }
                    Lifecycle.Event.ON_STOP -> {
                        log.i { "Приложение в фоне" }
                        MainThreadWatchdog.setForeground(false)
                        if (BuildConfig.DEBUG) StrictModeJournal.logRepeats()
                    }
                    else -> {}
                }
            }
        )
    }
}
