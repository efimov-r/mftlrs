/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleStartEffect
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.data.BreadcrumbData
import me.zhanghai.android.files.log.Journal
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import java.lang.reflect.Modifier

private val log = Logger("FileListScreen")

private const val NOTICEABLE_MISMATCH_MILLIS = 100L // дольше — видно глазом

private val STATE_CLASS_NAME = FileListUiState::class.java.name

// Журнал главного экрана по кадрам (снимок — в SideEffect: композиция кадра готова, отрисовка — следом):
// - снимок панели, крошки и списка — D при каждой смене: видно, в каком кадре меняется каждая часть;
// - рассинхрон частей (FileListScreenSnapshot.mismatch) — сколько длился: заметный (от NOTICEABLE_MISMATCH_MILLIS) — W и
//   последние события на диск, короткий — D (в debug — тоже W); итог за время на экране — I при уходе с экрана;
// - только debug: какие поля состояния изменились (V)
@Composable
internal fun FileListScreenTrace(
    state: FileListUiState,
    breadcrumbData: BreadcrumbData?,
    transition: FolderTransitionState,
) {
    val tracker = remember { ScreenTracker() }
    val content = state.content
    val snapshot = FileListScreenSnapshot(
        crumbPath = breadcrumbData?.let { it.paths.getOrNull(it.selectedIndex) },
        isSearchBar = state.topBar.isSearchExpanded,
        listDirectory = content.directory,
        isSearchList = content.isSearch,
        fileCount = content.files.size,
        isLoading = content.isLoading,
        isRefreshing = content.isRefreshing,
        hasError = content.errorText != null,
        viewType = content.viewType,
        transition = transition.kind,
        isTransitionHolding = transition.isHolding,
    )
    SideEffect { tracker.onFrame(state, snapshot) }
    LifecycleStartEffect(tracker) {
        onStopOrDispose { tracker.onStop() }
    }
}

private class ScreenTracker {
    private var lastSnapshot: FileListScreenSnapshot? = null
    private var lastState: FileListUiState? = null

    private var mismatch: String? = null
    private var mismatchStartMillis = 0L
    private var mismatchCount = 0
    private var noticeableCount = 0
    private var longestMillis = 0L

    fun onFrame(state: FileListUiState, snapshot: FileListScreenSnapshot) {
        if (BuildConfig.DEBUG) logStateDiff(state)
        if (snapshot == lastSnapshot) return
        lastSnapshot = snapshot
        log.d { "Кадр: ${snapshot.toLogString()}" }

        val newMismatch = snapshot.mismatch()
        if (newMismatch == mismatch) return
        val now = SystemClock.uptimeMillis()
        mismatch?.let { endMismatch(it, now) }
        mismatch = newMismatch
        mismatchStartMillis = now
        if (newMismatch != null) log.d { "Рассинхрон начался: $newMismatch" }
    }

    // Ушли с экрана: незакончившийся рассинхрон считается до ухода; на экране снова — снимок заново
    fun onStop() {
        mismatch?.let { endMismatch("$it (до ухода с экрана)", SystemClock.uptimeMillis()) }
        mismatch = null
        lastSnapshot = null
        if (mismatchCount == 0) return

        log.i {
            "Главный экран за время на экране: рассинхронов $mismatchCount, заметных (от $NOTICEABLE_MISMATCH_MILLIS мс) " +
                "$noticeableCount, самый долгий $longestMillis мс"
        }
        mismatchCount = 0
        noticeableCount = 0
        longestMillis = 0L
    }

    private fun endMismatch(text: String, now: Long) {
        val millis = now - mismatchStartMillis
        mismatchCount++
        longestMillis = maxOf(longestMillis, millis)
        val isNoticeable = millis >= NOTICEABLE_MISMATCH_MILLIS
        if (isNoticeable) {
            noticeableCount++
            Journal.dumpRecent("рассинхрон главного экрана")
        }
        val message = { "Рассинхрон $millis мс: $text" }
        if (isNoticeable || BuildConfig.DEBUG) log.w(null, message) else log.d(message)
    }

    private fun logStateDiff(state: FileListUiState) {
        val previous = lastState
        lastState = state
        if (previous == null || previous == state) return
        log.v { "Состояние: ${stateDiff(previous, state)}" }
    }
}

private fun FileListScreenSnapshot.toLogString(): String {
    val list = buildString {
        append(listDirectory.toLogString())
        append(if (isSearchList) ", поиск" else ", папка")
        append(", $fileCount шт")
        if (isLoading) append(", загрузка")
        if (isRefreshing) append(", обновление")
        if (hasError) append(", ошибка")
        append(", ${viewType.name.lowercase()}")
    }
    val shift = transition?.let { " | сдвиг ${it.name.lowercase()}${if (isTransitionHolding) ", ждёт папку" else ""}" }
    return "панель ${if (isSearchBar) "поиск" else "обычная"} | крошка ${crumbPath.toLogString()} | список $list" +
        shift.orEmpty()
}

// debug: какие поля изменились — «content.files [12]→[0], topBar.isSearchExpanded false→true». Отражением: в debug имена
// полей не сжаты R8
private fun stateDiff(old: Any, new: Any): String =
    mutableListOf<String>().apply { addDiff("", old, new) }.joinToString(", ")

private fun MutableList<String>.addDiff(name: String, old: Any?, new: Any?) {
    if (old == new) return
    val type = old?.javaClass
    if (type != null && type == new?.javaClass && type.name.startsWith(STATE_CLASS_NAME)) {
        for (field in type.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            addDiff(if (name.isEmpty()) field.name else "$name.${field.name}", field.get(old), field.get(new))
        }
        return
    }
    add("$name ${old.toDiffString()}→${new.toDiffString()}")
}

private fun Any?.toDiffString(): String = when (this) {
    null -> "null"
    is Collection<*> -> "[$size]"
    is Map<*, *> -> "{$size}"
    is CharSequence -> "«${toString().take(40)}»"
    else -> toString().take(80)
}
