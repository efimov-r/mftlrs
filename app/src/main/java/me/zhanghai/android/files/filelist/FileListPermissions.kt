/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.terminal.Termux
import me.zhanghai.android.files.util.createAppNotificationSettings
import me.zhanghai.android.files.util.createManageAppAllFilesAccessPermissionIntent
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat

// Запросы разрешений главного экрана. Создавать вместе с Activity: лаунчеры регистрируются до onStart.
// Файлы (minSdk 30 — только «Доступ ко всем файлам»): без доступа — объяснение при каждом возврате на экран, отказ —
// до следующего возврата; в папке хранилища вместо списка — «Нет доступа к файлам» с кнопкой. Уведомления (Android 13+)
// необязательны — спрашиваем два раза и хватит (Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT): системное окно при
// первом запуске, потом объяснение при первой фоновой операции. Дальше — только пункт в настройках mftlrs. Termux
// (RUN_COMMAND) — системное окно при нажатии «Открыть в Termux»
internal class FileListPermissions(
    private val activity: ComponentActivity,
    private val viewModelProducer: () -> FileListViewModel,
) {
    private val viewModel: FileListViewModel
        get() = viewModelProducer()

    private val requestAllFilesAccessLauncher = activity.registerForActivityResult(
        RequestAllFilesAccessContract(), ::onRequestAllFilesAccessResult
    )
    private val requestNotificationPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(), ::onRequestNotificationPermissionResult
    )
    private val requestTermuxPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(), ::onRequestTermuxPermissionResult
    )

    fun onResume() {
        viewModel.onStorageAccessMaybeChanged()
        ensureStorageAccess()
        if (!viewModel.isStorageAccessRequested) {
            requestNotificationPermissionFirstTime()
        }
    }

    // Ответ PermissionRationalePage
    fun onPermissionRationaleResult(rationale: PermissionRationale, shouldRequest: Boolean) {
        when (rationale) {
            PermissionRationale.ALL_FILES_ACCESS ->
                if (shouldRequest) {
                    requestAllFilesAccessLauncher.launch(Unit)
                } else {
                    viewModel.isStorageAccessRequested = false
                    requestNotificationPermissionFirstTime() // onResume не будет — первый вопрос про уведомления сейчас
                }
            PermissionRationale.NOTIFICATION ->
                if (shouldRequest) {
                    requestNotificationPermissionAgain()
                } else {
                    viewModel.isNotificationPermissionRequested = false
                }
        }
    }

    // «Разрешить» на экране «Нет доступа к файлам»: объяснение уже на экране — сразу настройки системы
    fun requestAllFilesAccess() {
        viewModel.isStorageAccessRequested = true
        requestAllFilesAccessLauncher.launch(Unit)
    }

    // Фоновая операция запущена: если про уведомления ещё не спрашивали — системное окно, если спрашивали один раз —
    // объяснение
    fun onFileJobStarted() {
        if (!canRequestNotificationPermission()) return
        when (Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT.valueCompat) {
            0 -> requestNotificationPermissionFirstTime()
            1 -> {
                Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT.putValue(2)
                viewModel.isNotificationPermissionRequested = true
                viewModel.showPermissionRationale(PermissionRationale.NOTIFICATION)
            }
        }
    }

    // «Открыть в Termux»: без разрешения RUN_COMMAND — сначала системное окно. После двух отказов Android его не
    // показывает и сразу отвечает отказом — тогда команда перехода в буфер (Termux.open)
    fun openInTermux(path: String) {
        if (Termux.hasRunCommandPermission(activity)) {
            Termux.open(path, activity)
            return
        }
        viewModel.termuxPendingPath = path
        requestTermuxPermissionLauncher.launch(Termux.PERMISSION_RUN_COMMAND)
    }

    private fun onRequestTermuxPermissionResult(isGranted: Boolean) {
        val path = viewModel.termuxPendingPath ?: return
        viewModel.termuxPendingPath = null
        Termux.open(path, activity)
    }

    private fun ensureStorageAccess() {
        if (viewModel.isStorageAccessRequested || Environment.isExternalStorageManager()) return
        viewModel.showPermissionRationale(PermissionRationale.ALL_FILES_ACCESS)
        viewModel.isStorageAccessRequested = true
    }

    private fun onRequestAllFilesAccessResult(isGranted: Boolean) {
        viewModel.isStorageAccessRequested = false
        if (isGranted) {
            viewModel.reload()
        }
    }

    private fun canRequestNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !viewModel.isNotificationPermissionRequested &&
            activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    // Первый раз — системное окно, без объяснения
    private fun requestNotificationPermissionFirstTime() {
        if (!canRequestNotificationPermission() ||
            Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT.valueCompat != 0) return
        Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT.putValue(1)
        viewModel.isNotificationPermissionRequested = true
        requestNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    // Второй раз, после объяснения: системное окно, а если Android его больше не покажет — настройки уведомлений
    private fun requestNotificationPermissionAgain() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (activity.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) {
            requestNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.isNotificationPermissionRequested = false
            activity.startActivitySafe(Intent::class.createAppNotificationSettings())
        }
    }

    // Отказ — больше ничего: следующий вопрос задаст onFileJobStarted
    private fun onRequestNotificationPermissionResult(isGranted: Boolean) {
        viewModel.isNotificationPermissionRequested = false
    }

    private class RequestAllFilesAccessContract : ActivityResultContract<Unit, Boolean>() {
        override fun createIntent(context: Context, input: Unit): Intent =
            Environment::class.createManageAppAllFilesAccessPermissionIntent(context.packageName)

        override fun parseResult(resultCode: Int, intent: Intent?): Boolean =
            Environment.isExternalStorageManager()
    }
}
