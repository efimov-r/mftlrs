/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch

class FlowExtensionsTest {
    // Прежний поток стоит в вызове, который прерыванию не поддаётся, — как сокет OkHttp
    @Test
    fun newValue_doesNotWaitForUninterruptibleCall() {
        val answer = CountDownLatch(1)
        val results = mutableListOf<String>()
        runBlocking {
            val isReading = CompletableDeferred<Unit>()
            val isSwitched = CompletableDeferred<Unit>()
            val values = MutableSharedFlow<String>(extraBufferCapacity = 1)
            val job = launch {
                values
                    .flatMapLatestWithoutJoin { value ->
                        flow {
                            if (value == "silent") {
                                isReading.complete(Unit)
                                withContext(Dispatchers.IO) { answer.awaitUninterruptibly() }
                            }
                            emit(value)
                        }
                    }
                    .collect {
                        results += it
                        isSwitched.complete(Unit)
                    }
            }
            values.subscriptionCount.awaitSubscriber()
            values.emit("silent")
            isReading.await()
            values.emit("fast")
            try {
                withTimeout(5_000) { isSwitched.await() }
            } finally {
                answer.countDown()
            }
            values.emit("last") // прежний вызов уже дорабатывает: его ответ не должен прийти
            withTimeout(5_000) { while (results.size < 2) delay(5) }
            job.cancel()
        }

        assertEquals(listOf("fast", "last"), results)
    }
}
