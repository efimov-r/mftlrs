/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.ActivityManager
import android.app.ActivityManager.AppTask
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.os.Environment
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.compat.getSystemServiceCompat
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.linux.storageVolumeRealPathOrNull
import me.zhanghai.android.files.util.extraPath

private val log = Logger("FileList")

// Одна папка — одно окно (decisions.md, «Окно извне: у каждой папки своё…»). Android заводит новую задачу на каждое
// открытие (documentLaunchMode="always"), прежнее окно той же папки ищем и закрываем сами: среди готовых задач Android
// ищет по классу Activity, а не по папке, а его intoExisting закрывает и редактор с правками поверх окна
internal object SeparateWindows {
    private val activities = mutableMapOf<Int, SeparateFileListActivity>() // по задаче; процесс выгружали — не все окна

    fun add(activity: SeparateFileListActivity) {
        activities[activity.taskId] = activity
    }

    fun remove(activity: SeparateFileListActivity) {
        if (activities[activity.taskId] === activity) activities -= activity.taskId
    }

    // Прежние окна той же папки закрываются; занятое — вперёд как есть, тогда true: activity не нужна
    fun replaceExisting(activity: SeparateFileListActivity): Boolean {
        val key = activity.intent.separateWindowKey
        val windows = activity.getSystemServiceCompat(ActivityManager::class.java).appTasks.filter {
            val info = it.taskInfo
            info != null && info.taskId != activity.taskId &&
                info.baseIntent.component?.className == SeparateFileListActivity::class.java.name &&
                info.baseIntent.separateWindowKey == key
        }
        val busyWindow = windows.find { it.isBusy }
        if (busyWindow != null) {
            log.d { "Папка уже открыта в окне ${busyWindow.taskInfo?.taskId}, оно занято — вперёд" }
            busyWindow.moveToFront()
            return true
        }
        for (window in windows) {
            log.d { "Папка уже открыта в окне ${window.taskInfo?.taskId} — оно закрывается" }
            window.finishAndRemoveTask()
        }
        return false
    }

    // Открыто ли больше одного окна с файлами (значок, новое окно, ярлык…); карточки без окна не в счёт
    fun hasSeveral(context: Context): Boolean =
        context.getSystemServiceCompat(ActivityManager::class.java).appTasks.count {
            val info = it.taskInfo
            info != null && info.numActivities > 0 && info.baseActivity?.className in FILE_LIST_ACTIVITIES
        } > 1

    private val FILE_LIST_ACTIVITIES =
        listOf(FileListActivity::class.java.name, SeparateFileListActivity::class.java.name)

    // Поверх окна что-то открыто (редактор, картинка, выбор приложения) или в нём самом начатое. Activity окна нет в
    // памяти (выгрузка процесса) — начатого уже нет; numActivities = 0 — только карточка (перезагрузка)
    private val AppTask.isBusy: Boolean
        get() {
            val info = taskInfo ?: return false
            if (info.numActivities == 0) return false
            val isCovered = info.topActivity?.className != SeparateFileListActivity::class.java.name
            return isCovered || activities[info.taskId]?.isBusy == true
        }
}

// Что открыто в окне: способ («Назад» и вопрос при выходе разные) и адрес. content:// — строкой: путь из него сразу
// спрашивает имя файла у другого приложения
private data class SeparateWindowKey(val launch: FileListLaunch, val address: String?)

private val Intent.separateWindowKey: SeparateWindowKey
    get() {
        val launch = FileListLaunch.of(this, isSeparateWindow = true, isResultExpected = false)
        val path = when {
            action == FileListActivity.ACTION_VIEW_DOWNLOADS -> downloadsPath
            data?.scheme == ContentResolver.SCHEME_CONTENT -> null
            else -> extraPath?.let { it.storageVolumeRealPathOrNull() ?: it }
        }
        return SeparateWindowKey(launch, path?.toUri()?.toString() ?: dataString)
    }

internal val downloadsPath: Path
    get() = Paths.get(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path)
