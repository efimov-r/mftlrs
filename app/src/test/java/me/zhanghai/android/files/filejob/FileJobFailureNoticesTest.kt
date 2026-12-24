/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

class FileJobFailureNoticesTest {
    private val notifications = CopyOnWriteArrayList<Int>() // видны сейчас
    private val executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }

    @Test
    fun shownInTime_noNotification() {
        val notices = createNotices(LONG_MILLIS)

        val job = notices.reportAsync(1)
        notices.onShown(1)

        job.await()
        assertTrue(notifications.isEmpty())
    }

    // Островок успел раньше, чем операция начала ждать
    @Test
    fun shownBeforeReport_noNotification() {
        val notices = createNotices(SHORT_MILLIS)

        notices.onShown(1)
        notices.reportAsync(1).await()

        assertTrue(notifications.isEmpty())
    }

    @Test
    fun notShown_notifiesUntilShown() {
        val notices = createNotices(SHORT_MILLIS)

        notices.reportAsync(1).await()
        assertEquals(listOf(1), notifications)

        notices.onShown(1)
        assertTrue(notifications.isEmpty())
    }

    // Свёрнутый островок показывает не все строки
    @Test
    fun severalFailures_onlyShownIsCanceled() {
        val notices = createNotices(SHORT_MILLIS)
        notices.reportAsync(1).await()
        notices.reportAsync(2).await()

        notices.onShown(2)
        notices.onShown(2) // каждая отрисовка строки

        assertEquals(listOf(1), notifications)
    }

    @Test
    fun canceledWhileWaiting_noNotification() {
        val notices = createNotices(LONG_MILLIS)

        interruptReport(notices, isCanceled = true)

        assertTrue(notifications.isEmpty())
    }

    // Сервис останавливают: ждать больше нельзя, об ошибке никто не знает
    @Test
    fun serviceStoppedWhileWaiting_notifiesAtOnce() {
        val notices = createNotices(LONG_MILLIS)

        interruptReport(notices, isCanceled = false)

        assertEquals(listOf(1), notifications)
    }

    private fun createNotices(showWaitMillis: Long) =
        FileJobFailureNotices(showWaitMillis, notify = { notifications += it.id }, cancel = { notifications -= it })

    private fun FileJobFailureNotices.reportAsync(id: Int): Future<*> =
        executor.submit { report(FileJobFailure(id, "", "")) { false } }

    private fun Future<*>.await() {
        get(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
    }

    private fun interruptReport(notices: FileJobFailureNotices, isCanceled: Boolean) {
        val thread = Thread { notices.report(FileJobFailure(1, "", "")) { isCanceled } }.apply { isDaemon = true }
        thread.start()
        thread.interrupt()
        thread.join(TIMEOUT_MILLIS)
        assertFalse(thread.isAlive)
    }
}

private const val SHORT_MILLIS = 50L
private const val LONG_MILLIS = 60_000L
private const val TIMEOUT_MILLIS = 5000L
