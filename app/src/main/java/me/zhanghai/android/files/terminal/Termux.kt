/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.terminal

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.appOpsManager
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.createViewAppInMarket
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.primaryText
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat

// «Открыть в Termux». Сразу в папке — через RUN_COMMAND (wiki Termux «RUN_COMMAND Intent»): нужны разрешение
// RUN_COMMAND у mftlrs, allow-external-apps в Termux и доступ Termux к памяти. Иначе — команда перехода в буфер и
// Termux как есть. Что не настроено — пункты раздела «Рекомендации» в настройках (SettingsPreferenceFragment)
object Termux {
    private const val PACKAGE_NAME = "com.termux"
    const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"

    private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    private const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
    // Новая сессия становится текущей, окно Termux не открывается: из фона без «Поверх других окон» Termux его не
    // откроет (Android 10+), окно открывает mftlrs — он в этот момент на экране
    private const val SESSION_ACTION_SWITCH_TO_NEW_SESSION_AND_DONT_OPEN_ACTIVITY = "2"
    // Оболочка пользователя — как у обычной сессии Termux
    private const val LOGIN_PATH = "/data/data/com.termux/files/usr/bin/login"

    // Ответ Termux в PendingIntent: Bundle "result", в нём код ошибки "err" (успех — Activity.RESULT_OK) и "errmsg"
    private const val EXTRA_RESULT = "result"
    private const val RESULT_ERR = "err"
    private const val RESULT_ERRMSG = "errmsg"
    // Текст отказа Termux при выключенном allow-external-apps содержит имя свойства — оно не переводится
    private const val ALLOW_EXTERNAL_APPS = "allow-external-apps"
    // Общая память: внутренняя и карты памяти — туда Termux пускает разрешение на память
    private const val SHARED_STORAGE_PREFIX = "/storage/"

    // AppOpsManager.OPSTR_MANAGE_EXTERNAL_STORAGE — системный API, в SDK его нет
    private const val OPSTR_MANAGE_EXTERNAL_STORAGE = "android:manage_external_storage"

    const val SETUP_STORAGE_COMMAND = "termux-setup-storage"
    const val ALLOW_EXTERNAL_APPS_COMMAND =
        "mkdir -p ~/.termux && echo 'allow-external-apps = true' >> ~/.termux/termux.properties" +
            " && termux-reload-settings"

    // Клиенты F-Droid; Google Play не предлагаем — работает ли RUN_COMMAND в сборке Termux оттуда, неизвестно
    private val F_DROID_CLIENTS = listOf(
        "org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify", "com.machiav3lli.fdroid"
    )
    private const val F_DROID_URL = "https://f-droid.org/packages/com.termux/"

    // Без отключённого Termux: у него нет экрана запуска
    val isInstalled: Boolean
        get() = packageManager.getLaunchIntentForPackage(PACKAGE_NAME) != null

    fun hasRunCommandPermission(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION_RUN_COMMAND) == PackageManager.PERMISSION_GRANTED

    // Сборка из F-Droid (targetSdk 28) берёт WRITE_EXTERNAL_STORAGE, новые сборки могут взять «Доступ ко всем файлам»
    val hasStorageAccess: Boolean
        get() {
            if (packageManager.checkPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE, PACKAGE_NAME) ==
                PackageManager.PERMISSION_GRANTED) {
                return true
            }
            return try {
                val uid = packageManager.getApplicationInfo(PACKAGE_NAME, 0).uid
                appOpsManager.unsafeCheckOpNoThrow(OPSTR_MANAGE_EXTERNAL_STORAGE, uid, PACKAGE_NAME) ==
                    AppOpsManager.MODE_ALLOWED
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
        }

    // Termux принял команду без отказа. Нет — пункт в «Рекомендациях»: и до первой попытки (allow-external-apps по
    // умолчанию выключен, а снаружи его не проверить), и после отказа
    val isExternalAppsAccepted: Boolean
        get() = Settings.TERMUX_EXTERNAL_APPS_ACCEPTED.valueCompat

    // Есть разрешение — сессия в папке и окно Termux; нет или Termux не принял — команда перехода в буфер
    fun open(path: String, context: Context) {
        if (hasRunCommandPermission(context) && runCommand(path, context)) {
            openTermux(context)
            return
        }
        openWithCommand(createCdCommand(path), R.string.termux_cd_command_copied, context)
    }

    // Команду пользователь вставит в Termux сам
    fun openWithCommand(command: String, @StringRes hintRes: Int, context: Context) {
        clipboardManager.primaryText = command
        openTermux(context)
        // Toast — поверх Termux: подсказку внизу экрана mftlrs уже не видно
        context.showToast(hintRes, Toast.LENGTH_LONG)
    }

    // Termux в клиенте F-Droid, нет клиента — страница F-Droid в браузере
    fun createInstallIntent(): Intent {
        val marketIntent = Intent::class.createViewAppInMarket(PACKAGE_NAME)
        val client = packageManager.queryIntentActivities(marketIntent, 0)
            .map { it.activityInfo.packageName }
            .firstOrNull { it in F_DROID_CLIENTS }
        return if (client != null) {
            marketIntent.setPackage(client)
        } else {
            Uri.parse(F_DROID_URL).createViewIntent()
        }
    }

    private fun openTermux(context: Context) {
        val intent = packageManager.getLaunchIntentForPackage(PACKAGE_NAME) ?: return
        context.startActivitySafe(intent)
    }

    // Termux проверяет команду и папку уже после запуска сервиса — отказ придёт в ResultReceiver
    private fun runCommand(path: String, context: Context): Boolean {
        val resultIntent = Intent(context, ResultReceiver::class.java).putExtra(EXTRA_WORKDIR, path)
        // Изменяемый: Termux дописывает в него ответ
        val pendingIntent = PendingIntent.getBroadcast(
            context, 0, resultIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val intent = Intent(ACTION_RUN_COMMAND)
            .setClassName(PACKAGE_NAME, RUN_COMMAND_SERVICE)
            .putExtra(EXTRA_PATH, LOGIN_PATH)
            .putExtra(EXTRA_WORKDIR, path)
            .putExtra(EXTRA_BACKGROUND, false)
            .putExtra(EXTRA_SESSION_ACTION, SESSION_ACTION_SWITCH_TO_NEW_SESSION_AND_DONT_OPEN_ACTIVITY)
            .putExtra(EXTRA_COMMAND_LABEL, context.getString(R.string.app_name))
            .putExtra(EXTRA_PENDING_INTENT, pendingIntent)
        return try {
            context.startService(intent)
            // Отказ из-за allow-external-apps придёт в ResultReceiver и вернёт false
            Settings.TERMUX_EXTERNAL_APPS_ACCEPTED.putValue(true)
            true
        } catch (e: Exception) {
            // Нет разрешения, Termux отключён или не даёт запустить сервис
            e.printStackTrace()
            false
        }
    }

    // Одинарные кавычки: внутри них оболочка ничего не раскрывает; сама кавычка — '\''
    private fun createCdCommand(path: String): String = "cd '${path.replace("'", "'\\''")}'"

    // Ответ Termux на RUN_COMMAND. Отказ приходит сразу, успех сессии в окне — только когда её закроют. При отказе
    // Termux сам молчит (кроме allow-external-apps): раз есть PendingIntent, сообщает вызвавший. Окно Termux уже
    // открыто — только подсказка поверх него
    class ResultReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = intent.getBundleExtra(EXTRA_RESULT) ?: return
            if (result.getInt(RESULT_ERR, Activity.RESULT_OK) == Activity.RESULT_OK) return
            val path = intent.getStringExtra(EXTRA_WORKDIR) ?: return
            // Текст ошибки — по-английски; надёжно в нём только имя свойства. Остальные причины разбираем сами
            val isExternalAppsRefused = result.getString(RESULT_ERRMSG)?.contains(ALLOW_EXTERNAL_APPS) == true
            if (isExternalAppsRefused) {
                Settings.TERMUX_EXTERNAL_APPS_ACCEPTED.putValue(false)
            }
            if (isExternalAppsRefused || path.startsWith(SHARED_STORAGE_PREFIX) && !hasStorageAccess) {
                // Есть что настроить — пункт в «Рекомендациях»; пока — команда перехода
                clipboardManager.primaryText = createCdCommand(path)
                context.showToast(R.string.termux_cd_command_copied, Toast.LENGTH_LONG)
            } else {
                // Папка недоступна самому Termux (/data, Android/data, чужие папки) или её уже нет: cd не поможет
                context.showToast(R.string.termux_cannot_open_folder, Toast.LENGTH_LONG)
            }
        }
    }
}
