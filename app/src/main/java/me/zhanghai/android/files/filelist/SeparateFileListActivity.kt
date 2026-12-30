/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.ActivityManager.TaskDescription
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import me.zhanghai.android.files.R

// Окно в своей задаче: папка, архив, ссылка на сервер, выбор файла из другого приложения, ярлыки папок (decisions.md,
// «Крошки-ссылки, реальный путь, „Назад“ и окна по способу открытия»). documentLaunchMode="always" в манифесте: каждое
// открытие — новая задача, прежнее окно той же папки закрывается (SeparateWindows); вызвавший ждёт ответ — в его
// задаче. Карточка в «Недавних» — пока окно открыто (autoRemoveFromRecents); у окна другого приложения в своей задаче
// заголовок «mftlrs · из <приложение>»
class SeparateFileListActivity : FileListActivity() {
    override val isSeparateWindow: Boolean
        get() = true

    val isBusy: Boolean
        get() = viewModel.isBusy

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (isFinishing || !isTaskRoot) return // в задаче вызвавшего заголовок карточки — его, не трогаем

        SeparateWindows.add(this)
        if (launch == FileListLaunch.OTHER_APP) setTaskDescription(createTaskDescription(createTaskLabel()))
    }

    override fun onDestroy() {
        super.onDestroy()

        SeparateWindows.remove(this)
    }

    override fun openInExistingWindow(): Boolean {
        if (!isTaskRoot || launch == FileListLaunch.PICK || !SeparateWindows.replaceExisting(this)) return false
        finishAndRemoveTask()
        return true
    }

    // Имя вызвавшего — по referrer: android-app://<пакет>
    private fun createTaskLabel(): String {
        val appName = getString(R.string.app_name)
        val packageName = referrer?.takeIf { it.scheme == "android-app" }?.host
        val callerName = packageName
            ?.takeIf { it != this.packageName }
            ?.let {
                try {
                    packageManager.getApplicationInfo(it, 0).loadLabel(packageManager).toString()
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }
            }
        return if (callerName != null) {
            getString(R.string.file_list_task_from_app_format, appName, callerName)
        } else {
            getString(R.string.file_list_task_from_other_app_format, appName)
        }
    }

    private fun createTaskDescription(label: String): TaskDescription =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            TaskDescription.Builder().setLabel(label).build()
        } else {
            @Suppress("DEPRECATION")
            TaskDescription(label)
        }
}
