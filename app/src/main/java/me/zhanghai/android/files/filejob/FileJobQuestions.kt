/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.ui.page.MftlrsPage

// Вопросы всех операций, на которые ещё не ответили: показывает FileJobQuestionActivity, где — FileJobQuestionPresenter
internal val fileJobQuestions = FileJobQuestionQueue()

// Страница-вопрос посреди операции, A — её ответ. По центру, тап мимо не закрывает: операция ждёт. Затемнение — у
// Activity: между вопросами подряд оно остаётся
internal interface FileJobQuestionPage<A : Any> : MftlrsPage {
    val dismissAnswer: A // «Назад»

    override val isCentered: Boolean
        get() = true

    override val hasCancel: Boolean
        get() = true

    override val isDismissibleOutside: Boolean
        get() = false

    override val scrimAlpha: Float
        get() = 0f
}

// Ответ на вопрос этой страницы — тому, кто её показал: колбэк в поля страницы не положить, она Parcelable
internal val LocalFileJobAnswer = staticCompositionLocalOf<(page: FileJobQuestionPage<*>, answer: Any) -> Unit> {
    error("Нет LocalFileJobAnswer: страница открыта не в окне вопроса операции")
}

@Composable
internal fun <A : Any> FileJobQuestionPage<A>.rememberAnswer(): (A) -> Unit {
    val onAnswer = LocalFileJobAnswer.current
    return remember(this, onAnswer) { { onAnswer(this, it) } }
}

internal class FileJobQuestion(
    val page: FileJobQuestionPage<*>,
    val windowTaskId: Int?, // окно, из которого начата операция; null — начата извне
    val notificationTitle: String,
    val notificationText: String?,
) {
    val answer = CompletableDeferred<Any>()

    var isSeen = false // уже был на экране: уведомление о нём — без звука (только главный поток)
}

// Очередь: на экране один вопрос, первый. Операция задаёт один вопрос и ждёт, другие операции идут дальше
internal class FileJobQuestionQueue {
    private val _questions = MutableStateFlow<List<FileJobQuestion>>(emptyList())
    val questions: StateFlow<List<FileJobQuestion>> = _questions.asStateFlow()

    // Поток операции ждёт здесь; прервали (операцию отменили) — вопрос снимается
    @Throws(InterruptedException::class)
    fun <A : Any> ask(
        page: FileJobQuestionPage<A>,
        windowTaskId: Int?,
        notificationTitle: String,
        notificationText: String?,
    ): A {
        val question = FileJobQuestion(page, windowTaskId, notificationTitle, notificationText)
        _questions.update { it + question }
        try {
            @Suppress("UNCHECKED_CAST") // ответ отдаёт сама страница (rememberAnswer) или её dismissAnswer
            return runBlocking { question.answer.await() } as A
        } finally {
            _questions.update { it - question }
        }
    }

    // Считается только первый ответ
    fun answer(question: FileJobQuestion, answer: Any) {
        if (question.answer.complete(answer)) _questions.update { it - question }
    }
}

// Над каким из своих экранов показать вопрос: окно операции на экране — над ним, нет — над тем, что впереди (последний).
// null — на экране своих нет
internal fun <T> questionHost(screens: List<T>, windowTaskId: Int?, taskId: (T) -> Int): T? =
    screens.lastOrNull { taskId(it) == windowTaskId } ?: screens.lastOrNull()
