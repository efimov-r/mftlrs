/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.app.powerManager
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat

// Пункт «Рекомендаций» «Разрешить работу в фоне»: прошивка может остановить свёрнутый mftlrs вместе с операцией
// (docs/ai/bugs.md, «Infinix: свёрнутый mftlrs замораживается…»). Какие телефоны так делают, заранее не узнать — пункт
// на всех (владелец, 2026-12-30), пока ограничение не снято; вернули ограничение — пункт выйдет снова
internal object BackgroundWork {
    // «Управление энергосбережением для приложений» у Transsion (Infinix, Tecno, itel): в меню телефона его не найти, а
    // «Без ограничений» в «Аккумуляторе» приложения там не помогает
    private const val ACTION_APP_SAVING = "com.transsion.batterylab.app_saving"

    // Выбранное на экране Transsion снаружи не прочитать — там пункт пропадает, когда экран открыли
    val recommendation: SettingsRecommendation?
        get() = when {
            hasAppSaving -> SettingsRecommendation.BACKGROUND_WORK_APP_SAVING.takeIf {
                Settings.APP_SAVING_OPENED_MODEL.valueCompat != Build.MODEL
            }
            powerManager.isIgnoringBatteryOptimizations(application.packageName) -> null
            else -> SettingsRecommendation.BACKGROUND_WORK
        }

    fun openAppSaving(context: Context) {
        Settings.APP_SAVING_OPENED_MODEL.putValue(Build.MODEL)
        context.startActivitySafe(Intent(ACTION_APP_SAVING))
    }

    private val hasAppSaving: Boolean
        get() {
            val activity = packageManager.resolveActivity(Intent(ACTION_APP_SAVING), PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo
            return activity != null && activity.exported && activity.permission == null
        }
}
