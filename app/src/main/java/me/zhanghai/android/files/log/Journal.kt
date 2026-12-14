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
// - debug: всё (V–E) — в logcat и в файл; там же замеры: кадры (FrameJournal), сторож главного потока
//   (MainThreadWatchdog), StrictMode, экраны (ScreenJournal), снимки главного экрана;
// - release: только I, W, E — в logcat и в файл; V и D R8 вырезает вместе со строками, замеров нет: в обычной работе
//   журнал не нагружает приложение.
// Без initialize (root-процесс) — только logcat. Пароли в ссылках прячутся (hideJournalSecrets). Ошибка любой части
// журнала не роняет приложение (JournalPart)
object Journal {
    private const val TAG = "Journal"
    private const val LOGCAT_MAX_CHARS = 4000 // длиннее logcat обрезает
    private const val MAX_WRITE_FAILURES = 20

    private val log = Logger(TAG)

    private val initializePart = JournalPart("запуск журнала")
    private val writePart = JournalPart("запись строки", MAX_WRITE_FAILURES)
    private val lifecyclePart = JournalPart("экран и фон")

    // Теги замеров: их строки — не «действие» для lastEvent
    private val MEASURE_TAGS = setOf(FRAMES_TAG, MAIN_THREAD_TAG, STRICT_MODE_TAG, TAG, PROCESS_EXIT_TAG)

    @Volatile
    private var writer: JournalWriter? = null

    // Последнее действие приложения (D или I не замеров) — «после чего» у долгого кадра и зависания
    @Volatile
    var lastEvent: String? = null
        private set

    // Первым при запуске процесса приложения (AppProvider): падения в остальной инициализации тоже попадут в файл
    @OptIn(DelicateCoroutinesApi::class)
    fun initialize(application: Application) {
        initializePart.guard {
            if (writer != null) return
            writer = JournalWriter(application).apply { start() }
            installCrashHandler()
            log.i { sessionHeader(application) }
            JulJournal.install() // slf4j находит своего поставщика сам (Slf4jJournalProvider)
            if (BuildConfig.DEBUG) {
                StrictModeJournal.enable()
                FrameJournal.register(application)
                ScreenJournal.register(application)
            }
            // После onCreate всех провайдеров: ProcessLifecycleOwner ставит свой
            Handler(Looper.getMainLooper()).post { lifecyclePart.guard { observeProcessLifecycle() } }
            GlobalScope.launch(Dispatchers.IO) { logPreviousProcessExits(application) }
        }
    }

    fun write(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        if (!BuildConfig.DEBUG && level < LogLevel.INFO) return
        writePart.guard {
            val text = hideJournalSecrets(message)
            toLogcat(level, tag, text, throwable)
            if ((level == LogLevel.DEBUG || level == LogLevel.INFO) && tag !in MEASURE_TAGS &&
                !tag.startsWith(LIBRARY_TAG_PREFIX)) {
                lastEvent = "$tag: $text"
            }
            writer?.add(
                JournalEntry(
                    wallMillis = System.currentTimeMillis(),
                    uptimeMillis = SystemClock.uptimeMillis(),
                    thread = Thread.currentThread().name,
                    level = level,
                    tag = tag,
                    message = text,
                    throwable = throwable,
                )
            )
        }
    }

    // Ошибка самого журнала — только в logcat: журнал здесь уже не помощник
    fun reportFailure(text: String, throwable: Throwable) {
        try {
            Log.e(TAG, "Журнал: $text", throwable)
        } catch (e: Throwable) {
        }
    }

    // Очередь — на диск сейчас, в этом потоке (падение)
    fun flush() {
        writer?.flush()
    }

    // Папка журнала — для стеков ANR; null — без initialize или нет доступа
    internal fun directory(): File? = writer?.directory()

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

    // Приложение на экране и в фоне — границы сеансов в файле. debug: сторож главного потока — только пока на экране
    // (в release его нет: владелец, 2026-12-14; включить — убрать условие)
    private fun observeProcessLifecycle() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                lifecyclePart.guard {
                    when (event) {
                        Lifecycle.Event.ON_START -> {
                            log.i { "Приложение на экране" }
                            if (BuildConfig.DEBUG) MainThreadWatchdog.setForeground(true)
                        }
                        Lifecycle.Event.ON_STOP -> {
                            log.i { "Приложение в фоне" }
                            if (BuildConfig.DEBUG) {
                                MainThreadWatchdog.setForeground(false)
                                StrictModeJournal.logRepeats()
                            }
                        }
                        else -> {}
                    }
                }
            }
        )
    }
}
