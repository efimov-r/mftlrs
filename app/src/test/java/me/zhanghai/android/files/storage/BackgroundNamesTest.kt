/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class BackgroundNamesTest {
    private val background = QueueDispatcher()
    private var nowMillis = 1_000_000L
    private val changes = mutableListOf<Pair<String, String>>()
    private var readCount = 0
    private var answer: String? = "Фото"

    private val names = names()

    private fun names(saved: Map<String, String> = emptyMap()) = BackgroundNames(
        scope = CoroutineScope(background),
        nowMillis = { nowMillis },
        load = { saved },
        onChange = { key, name -> changes += key to name },
    )

    private fun BackgroundNames.get(): String? = get("uri") {
        readCount++
        answer
    }

    @Test
    fun unknown_readInBackground() {
        assertNull(names.get())
        assertEquals(0, readCount) // вызвавший не ждёт

        background.runAll()

        assertEquals("Фото", names.get())
        assertEquals(listOf("uri" to "Фото"), changes)
    }

    @Test
    fun saved_returnedAtOnceThenRefreshed() {
        val names = names(saved = mapOf("uri" to "Старое"))

        assertEquals("Старое", names.get())
        background.runAll()

        assertEquals("Фото", names.get())
        assertEquals(listOf("uri" to "Фото"), changes)
    }

    @Test
    fun sameName_noChange() {
        val names = names(saved = mapOf("uri" to "Фото"))

        names.get()
        background.runAll()

        assertEquals(1, readCount)
        assertTrue(changes.isEmpty())
    }

    // Экран перерисовывается часто: чужой процесс каждый раз не спрашиваем
    @Test
    fun oftenAsked_readOncePerInterval() {
        repeat(5) {
            names.get()
            background.runAll()
        }
        assertEquals(1, readCount)

        nowMillis += NAME_READ_INTERVAL_MILLIS
        names.get()
        background.runAll()
        assertEquals(2, readCount)
    }

    // Приложение не отвечает: второго запроса нет, сколько бы ни прошло
    @Test
    fun notAnswered_notAskedAgain() {
        names.get()
        nowMillis += NAME_READ_INTERVAL_MILLIS * 10
        names.get()

        assertEquals(1, background.size)
    }

    @Test
    fun noName_keepsKnown() {
        answer = null
        val names = names(saved = mapOf("uri" to "Старое"))

        names.get()
        background.runAll()

        assertEquals("Старое", names.get())
        assertTrue(changes.isEmpty())
    }

    // Папку удалили и добавили снова: имя спрашивается сразу, без ожидания интервала
    @Test
    fun forgotten_readAgain() {
        names.get()
        background.runAll()

        assertEquals(setOf("uri"), names.retain(emptySet()))
        assertNull(names.get())
        background.runAll()

        assertEquals(2, readCount)
        assertEquals("Фото", names.get())
    }

    @Test
    fun used_notForgotten() {
        names.get()
        background.runAll()

        assertTrue(names.retain(setOf("uri", "другая")).isEmpty())
        assertEquals("Фото", names.get())
    }
}

// Фон, который работает, только когда скажут
private class QueueDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    val size: Int
        get() = queue.size

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue += block
    }

    fun runAll() {
        while (true) (queue.removeFirstOrNull() ?: return).run()
    }
}
