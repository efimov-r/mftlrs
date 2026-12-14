/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager

private val log = Logger("Screens")
private val part = JournalPart("экраны")

// Только debug (Journal): какие Activity и фрагменты открываются и закрываются — по ним видно, на каком экране что
// случилось. Фрагменты — через FragmentManager каждой FragmentActivity, вложенные тоже. Окна-страницы Compose пишет сам
// стек (MftlrsPageStack, тег Pages)
internal object ScreenJournal : Application.ActivityLifecycleCallbacks {
    fun register(application: Application) {
        part.guard { application.registerActivityLifecycleCallbacks(this) }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        part.guard {
            val restored = if (savedInstanceState != null) " (восстановлен)" else ""
            log.d { "Открыт ${activity.javaClass.simpleName}$restored" }
            (activity as? FragmentActivity)?.supportFragmentManager
                ?.registerFragmentLifecycleCallbacks(FragmentJournal, true)
        }
    }

    override fun onActivityResumed(activity: Activity) {
        part.guard { log.d { "На экране ${activity.javaClass.simpleName}" } }
    }

    override fun onActivityDestroyed(activity: Activity) {
        part.guard {
            val reason = if (activity.isChangingConfigurations) " (пересоздаётся)" else ""
            log.d { "Закрыт ${activity.javaClass.simpleName}$reason" }
        }
    }

    override fun onActivityStarted(activity: Activity) {}

    override fun onActivityPaused(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {}

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
}

private object FragmentJournal : FragmentManager.FragmentLifecycleCallbacks() {
    override fun onFragmentCreated(fm: FragmentManager, f: Fragment, savedInstanceState: Bundle?) {
        part.guard { log.d { "Фрагмент открыт: ${f.javaClass.simpleName}" } }
    }

    override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
        part.guard { log.d { "Фрагмент закрыт: ${f.javaClass.simpleName}" } }
    }
}
