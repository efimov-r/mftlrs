/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import java8.nio.file.AccessDeniedException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.file.FileContentException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

class ImageErrorTest {
    private val path = "/storage/emulated/0/Download/a.jpg"

    @Test
    fun fileItself_noRetry() {
        assertFalse(canRetryImage(FileContentException(IOException("unimplemented"))))
        assertFalse(canRetryImage(NoSuchFileException(path)))
        assertFalse(canRetryImage(UnsupportedOperationException()))
    }

    @Test
    fun connectionOrAccess_retry() {
        assertTrue(canRetryImage(ConnectException("Connection refused")))
        assertTrue(canRetryImage(IOException("read", SocketTimeoutException("timeout"))))
        assertTrue(canRetryImage(AccessDeniedException(path)))
        assertTrue(canRetryImage(IOException("read failed: EIO (I/O error)")))
    }

    // Не хватило памяти: файл цел, второй раз может и открыться
    @Test
    fun outOfMemory_retry() {
        assertTrue(canRetryImage(RuntimeException(OutOfMemoryError())))
    }
}
