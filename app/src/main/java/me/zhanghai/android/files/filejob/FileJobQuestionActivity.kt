/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.core.graphics.Insets
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.ui.page.PAGE_DIALOG_HIDE_MILLIS
import me.zhanghai.android.files.ui.page.PAGE_DIALOG_SHOW_MILLIS
import me.zhanghai.android.files.ui.page.awaitPageDialogDrawn
import me.zhanghai.android.files.ui.theme.MFTLRS_SCRIM_ALPHA
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import me.zhanghai.android.files.util.layoutInNavigation
import me.zhanghai.android.files.util.layoutInStatusBar

private const val EXTRA_FROM_NOTIFICATION = "me.zhanghai.android.files.extra.FROM_NOTIFICATION"

// После ответа операция часто сразу спрашивает снова (следующий файл): столько ждём, прежде чем снимать затемнение
private const val NEXT_QUESTION_WAIT_MILLIS = 100L

// Прозрачная Activity с вопросом операции — одна на все вопросы: ошибка, конфликт, пароль. Показывает первый вопрос
// очереди (FileJobQuestions); ответили или операцию отменили — окно уходит, на том же затемнении появляется следующий,
// вопросов больше нет — закрывается. Где открыть, решает FileJobQuestionPresenter. Ушли, не ответив, — вопрос остаётся
// в очереди
internal class FileJobQuestionActivity : AppActivity() {
    private val viewModel by viewModels<FileJobQuestionViewModel>()

    private val onAnswer: (FileJobQuestionPage<*>, Any) -> Unit = { page, answer ->
        viewModel.question?.takeIf { it.page === page }?.let { fileJobQuestions.answer(it, answer) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_FROM_NOTIFICATION, false) &&
            FileJobQuestionPresenter.openWindowFromNotification()
        ) {
            finish()
            return
        }
        FileJobQuestionPresenter.onQuestionActivityOpened(this)
        setContent {
            MftlrsTheme {
                BackHandler {} // между вопросами; у окна вопроса «Назад» своё
                QuestionScrim(isShown = viewModel.isScrimShown)
                CompositionLocalProvider(LocalFileJobAnswer provides onAnswer) {
                    // Отступы — для панели снизу; у диалога (isCentered) своё окно и свои
                    MftlrsPageContainer(
                        stack = viewModel.stack,
                        windowInsets = Insets.NONE,
                        imeInset = 0,
                        isUnprompted = true,
                    )
                }
            }
        }
        // Затемнение — и под системными панелями
        findViewById<View>(android.R.id.content).apply {
            layoutInStatusBar = true
            layoutInNavigation = true
        }
        lifecycleScope.launch { showQuestions() }
    }

    private suspend fun showQuestions() {
        // После поворота — прежний
        var question = viewModel.question ?: awaitQuestion(NEXT_QUESTION_WAIT_MILLIS, isAnyPlace = true)
        while (question != null) {
            show(question)
            awaitClosed(question)
            question = awaitNextQuestion()
        }
        finish()
    }

    private fun show(question: FileJobQuestion) {
        viewModel.isScrimShown = true
        if (viewModel.question === question) return
        viewModel.question = question
        question.isSeen = true
        viewModel.stack.reset(question.page)
    }

    // Ответили кнопкой, операцию отменили или закрыли окно «Назад»
    private suspend fun awaitClosed(question: FileJobQuestion) {
        val stack = viewModel.stack
        combine(fileJobQuestions.questions, stack.entries) { questions, entries ->
            question !in questions || entries.isEmpty()
        }.first { it }
        fileJobQuestions.answer(question, question.page.dismissAnswer) // ответ уже есть — не считается
        if (stack.isOpen) stack.close() // операцию отменили
        viewModel.question = null
    }

    // Прежнее окно уходит целиком, потом появляется следующее
    private suspend fun awaitNextQuestion(): FileJobQuestion? {
        val hiddenMillis = SystemClock.uptimeMillis() + PAGE_DIALOG_HIDE_MILLIS
        var question = awaitQuestion(NEXT_QUESTION_WAIT_MILLIS)
        if (question == null) {
            viewModel.isScrimShown = false
            question = awaitQuestion(PAGE_DIALOG_HIDE_MILLIS.toLong())
        }
        if (question != null) delay(hiddenMillis - SystemClock.uptimeMillis())
        return question
    }

    private suspend fun awaitQuestion(timeoutMillis: Long, isAnyPlace: Boolean = false): FileJobQuestion? =
        withTimeoutOrNull(timeoutMillis) {
            fileJobQuestions.questions
                .map { it.firstOrNull() }
                .first { it != null && (isAnyPlace || FileJobQuestionPresenter.isPlaceFor(it, this@FileJobQuestionActivity)) }
        }

    companion object {
        fun createNotificationIntent(context: Context): Intent =
            Intent(context, FileJobQuestionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_FROM_NOTIFICATION, true)
    }
}

// Переживает пересоздание (поворот, тема, язык)
internal class FileJobQuestionViewModel : ViewModel() {
    val stack = MftlrsPageStack("fileJobQuestion")

    var question: FileJobQuestion? = null // на экране; null — окно уходит

    var isScrimShown by mutableStateOf(false)
}

@Composable
private fun QuestionScrim(isShown: Boolean) {
    val alpha = remember { Animatable(0f) }
    val color = MaterialTheme.colorScheme.scrim

    LaunchedEffect(isShown) {
        if (isShown) awaitPageDialogDrawn() // вместе с окном вопроса
        alpha.animateTo(
            targetValue = if (isShown) MFTLRS_SCRIM_ALPHA else 0f,
            animationSpec = tween(if (isShown) PAGE_DIALOG_SHOW_MILLIS else PAGE_DIALOG_HIDE_MILLIS),
        )
    }

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind { drawRect(color, alpha = alpha.value) },
    )
}
