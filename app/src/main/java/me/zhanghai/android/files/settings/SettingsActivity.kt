/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.settings

import android.os.Bundle
import android.view.View
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import me.zhanghai.android.files.util.layoutInNavigation
import me.zhanghai.android.files.util.layoutInStatusBar

private const val CLOSE_ANIMATION_MILLIS = 300L // уход панели снизу; диалог уходит быстрее

// Вход в настройки извне (кнопка настроек приложения в системе): прозрачная Activity, внутри — тот же стек страниц,
// что в панели мест, с SettingsPage; окно закрыли — Activity закрывается. В самом приложении настройки — страница
// стека мест главного экрана
class SettingsActivity : AppActivity() {
    private val viewModel by viewModels<SettingsHostViewModel>()

    private var windowInsets by mutableStateOf(Insets.NONE)
    private var imeInset by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val stack = viewModel.stack
        if (!stack.isOpen) stack.reset(SettingsPage) // первый запуск или после выгрузки процесса
        setContent {
            MftlrsTheme {
                MftlrsPageContainer(stack = stack, windowInsets = windowInsets, imeInset = imeInset)
            }
        }
        // Как у FileListActivity: окно во весь экран, отступы под системные панели и клавиатуру — контейнеру
        findViewById<View>(android.R.id.content).apply {
            layoutInStatusBar = true
            layoutInNavigation = true
            setOnApplyWindowInsetsListener { view, insets ->
                val insetsCompat = WindowInsetsCompat.toWindowInsetsCompat(insets, view)
                windowInsets = insetsCompat.getInsets(WindowInsetsCompat.Type.systemBars())
                imeInset = insetsCompat.getInsets(WindowInsetsCompat.Type.ime()).bottom
                insets
            }
        }

        lifecycleScope.launch {
            stack.entries.first { it.isEmpty() }
            delay(CLOSE_ANIMATION_MILLIS) // окно успевает уйти
            finish()
        }
    }
}

// Стек страниц переживает пересоздание (поворот, тема, язык)
internal class SettingsHostViewModel : ViewModel() {
    val stack = MftlrsPageStack("settings")
}
