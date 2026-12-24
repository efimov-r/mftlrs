/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.core.graphics.Insets
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.ui.theme.MftlrsTheme

private const val CLOSE_ANIMATION_MILLIS = 250L // уход диалога — 200 мс (PageDialog)

// Прозрачная Activity с окном-вопросом операции (ошибка, конфликт), устройство — как у SettingsActivity. Операция ждёт
// ответа и получает его ровно один раз: кнопкой (answerOnce) или, если окно закрыли без неё, answerDismissed
// TODO(mftlrs): вопрос покажут сами экраны, Activity останется для запуска извне (todo, «Следующая сессия»)
internal abstract class FileJobQuestionActivity : AppActivity() {
    private val viewModel by viewModels<FileJobQuestionHostViewModel>()

    protected abstract fun createPage(): MftlrsPage

    // Отдать странице колбэк ответа (Local…Answer)
    @Composable
    protected abstract fun ProvideAnswer(content: @Composable () -> Unit)

    // Ответ, когда окно закрыли без кнопки
    protected abstract fun answerDismissed()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val stack = viewModel.stack
        if (!viewModel.isAnswered && !stack.isOpen) stack.reset(createPage())
        setContent {
            MftlrsTheme {
                ProvideAnswer {
                    // Отступы — для панели снизу; у диалога своё окно и свои
                    MftlrsPageContainer(
                        stack = stack,
                        windowInsets = Insets.NONE,
                        imeInset = 0,
                        isAlwaysDialog = true,
                    )
                }
            }
        }

        lifecycleScope.launch {
            stack.entries.first { it.isEmpty() }
            answerOnce { answerDismissed() } // «Назад»; после кнопки ответ уже есть
            delay(CLOSE_ANIMATION_MILLIS) // окно успевает уйти
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        if (isFinishing) answerOnce { answerDismissed() }
    }

    protected fun answerOnce(answer: () -> Unit) {
        if (viewModel.isAnswered) return
        viewModel.isAnswered = true
        answer()
    }
}

// Стек и отметка об ответе переживают пересоздание (поворот, тема, язык)
internal class FileJobQuestionHostViewModel : ViewModel() {
    val stack = MftlrsPageStack("fileJobQuestion")

    var isAnswered = false
}
