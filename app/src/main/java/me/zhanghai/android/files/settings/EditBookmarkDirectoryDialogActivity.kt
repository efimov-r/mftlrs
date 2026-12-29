/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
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
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.layoutInNavigation
import me.zhanghai.android.files.util.layoutInStatusBar

private const val CLOSE_ANIMATION_MILLIS = 300L // уход панели снизу; диалог уходит быстрее

// Окна закладки — прозрачная Activity со стеком страниц, как SettingsActivity: правка (EditBookmarkPage и вопрос об
// удалении) — из панели мест и экрана «Закладки папок» на Views, добавление (AddBookmarkPage) — из этого экрана; на
// главном экране добавление — страница его стека. Окно закрыли — Activity закрывается
class EditBookmarkDirectoryDialogActivity : AppActivity() {
    private val args by args<Args>()

    private val viewModel by viewModels<EditBookmarkViewModel>()

    private var windowInsets by mutableStateOf(Insets.NONE)
    private var imeInset by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        viewModel.open(args.page)
        val stack = viewModel.stack
        setContent {
            MftlrsTheme {
                MftlrsPageContainer(
                    stack = stack,
                    windowInsets = windowInsets,
                    imeInset = imeInset,
                    opensWithActivity = true,
                )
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

    @Parcelize
    class Args(val page: MftlrsPage) : ParcelableArgs
}

// Стек страниц переживает пересоздание (поворот, тема, язык)
internal class EditBookmarkViewModel : ViewModel() {
    val stack = MftlrsPageStack("editBookmark")
    private var isOpened = false

    // Один раз: поворот, пока закрытое окно уходит, не открывает его снова
    fun open(page: MftlrsPage) {
        if (isOpened) return
        isOpened = true
        stack.reset(page)
    }
}
