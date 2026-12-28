/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.cert.CertificateException

class FileContentErrorTest {
    private val path = "/storage/emulated/0/Download/a.mp3"

    // Так отвечают MediaMetadataRetriever и разбор APK
    private val parserErrors = listOf(
        RuntimeException("setDataSource failed: status = 0x80000000"),
        IllegalArgumentException("$path does not exist"),
        IOException("ApplicationInfo is null"),
        IllegalStateException("Too deep"),
    )

    @Test
    fun readableFile_isDamaged() {
        for (parserError in parserErrors) {
            val error = contentError(parserError) {}
            assertEquals(FileError(FileErrorReason.DAMAGED, null, null), error.toFileError())
            assertSame(parserError, error.cause)
        }
    }

    // Разбор бросает и то, что у остальных ошибок значит другое: хранилище не умеет, сертификат сервера не принят
    @Test
    fun readableFile_parserReasonIsNotShown() {
        val parserErrors = listOf(UnsupportedOperationException("compression"), CertificateException("bad DER"))
        for (parserError in parserErrors) {
            assertEquals(FileErrorReason.DAMAGED, contentError(parserError) {}.toFileError().reason)
        }
    }

    @Test
    fun unreadableFile_isReadError() {
        for (parserError in parserErrors) {
            val notFound = NoSuchFileException(path)
            assertSame(notFound, contentError(parserError) { throw notFound })
            assertSame(parserError, notFound.suppressed.single())
        }
        assertEquals(
            FileErrorReason.ACCESS_DENIED,
            contentError(parserErrors[0]) { throw AccessDeniedException(path) }.toFileError().reason,
        )
    }

    @Test
    fun knownReason_fileIsNotReadAgain() {
        val knownErrors = listOf(
            NoSuchFileException(path),
            // Общая ошибка с ответом сервера — о чтении: ответ не теряем
            FileSystemException(path, null, "451 Local error in processing"),
            IllegalArgumentException(AccessDeniedException(path)),
            IOException("No response from the server for 30 s", SocketTimeoutException("timeout")),
            IOException("read failed: EIO (I/O error)"),
            // Не хватило памяти на большую картинку: файл цел
            RuntimeException(OutOfMemoryError()),
            FileContentException(IOException("ApplicationInfo is null")),
        )
        for (error in knownErrors) {
            assertSame(error, contentError(error) { fail("Причина уже известна: $error") })
        }
    }

    // Провайдер отдал ту же самую ошибку второй раз: сама себе причиной она быть не может
    @Test
    fun sameErrorAgain() {
        val error = IOException("Stream closed")
        assertSame(error, contentError(error) { throw error })
    }
}
