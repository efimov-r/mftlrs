/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Parcel
import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

class FileJobQuestionQueueTest {
    private val queue = FileJobQuestionQueue()
    private val executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }

    @Test
    fun ask_waitsForAnswerAndLeavesQueue() {
        val job = ask("a")

        queue.answer(awaitQuestions("a").single(), "ответ")

        assertEquals("ответ", job.await())
        awaitQuestions()
    }

    @Test
    fun severalJobs_inOrderOfAsking() {
        ask("a")
        awaitQuestions("a")
        ask("b")
        awaitQuestions("a", "b")
        ask("c")
        val questions = awaitQuestions("a", "b", "c")

        queue.answer(questions.first(), "ответ")

        awaitQuestions("b", "c")
    }

    // Нажали в окне, которое ещё уходит
    @Test
    fun secondAnswer_isIgnored() {
        val job = ask("a")
        val question = awaitQuestions("a").single()

        queue.answer(question, "первый")
        queue.answer(question, "второй")

        assertEquals("первый", job.await())
    }

    @Test
    fun answerOne_othersKeepWaiting() {
        val first = ask("a")
        awaitQuestions("a")
        val second = ask("b")
        val questions = awaitQuestions("a", "b")

        queue.answer(questions[1], "ответ b") // вопрос другого окна

        assertEquals("ответ b", second.await())
        assertTrue(!first.isDone)
        awaitQuestions("a")
    }

    @Test
    fun canceledJob_leavesQueue() {
        ask("a")
        awaitQuestions("a")
        val canceled = executor.submit(Callable { runCatching { askHere("b") } })
        awaitQuestions("a", "b")

        canceled.cancel(true)

        awaitQuestions("a")
    }

    @Test
    fun interruptedThread_throwsInterrupted() {
        val job = executor.submit(Callable {
            Thread.currentThread().interrupt()
            askHere("a")
        })

        val exception = runCatching { job.get(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS) }.exceptionOrNull()

        assertTrue((exception as ExecutionException).cause is InterruptedException)
        awaitQuestions()
    }

    @Test
    fun questionHost_windowOfJobIfVisible() {
        assertEquals(1, questionHost(listOf(1, 2), windowTaskId = 1) { it })
    }

    @Test
    fun questionHost_windowHiddenOrNone_front() {
        assertEquals(2, questionHost(listOf(1, 2), windowTaskId = 3) { it })
        assertEquals(2, questionHost(listOf(1, 2), windowTaskId = null) { it })
    }

    // Над окном открыт другой экран той же задачи — над верхним из них
    @Test
    fun questionHost_topScreenOfWindow() {
        val screens = listOf("окно" to 1, "свойства" to 1, "другое" to 2)

        assertEquals("свойства" to 1, questionHost(screens, windowTaskId = 1) { it.second })
    }

    @Test
    fun questionHost_nothingVisible() {
        assertNull(questionHost(emptyList<Int>(), windowTaskId = 1) { it })
    }

    private fun askHere(name: String): String = queue.ask(TestPage(name), 1, "", null)

    private fun ask(name: String): Future<String> = executor.submit(Callable { askHere(name) })

    private fun Future<String>.await(): String = get(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)

    private fun awaitQuestions(vararg names: String): List<FileJobQuestion> =
        runBlocking {
            withTimeout(TIMEOUT_MILLIS) {
                queue.questions.first { questions -> questions.map { (it.page as TestPage).name } == names.toList() }
            }
        }
}

private const val TIMEOUT_MILLIS = 5000L

private class TestPage(val name: String) : FileJobQuestionPage<String> {
    override val dismissAnswer: String
        get() = "закрыто"

    @Composable
    override fun MftlrsPageScope.Content() {}

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {}
}
