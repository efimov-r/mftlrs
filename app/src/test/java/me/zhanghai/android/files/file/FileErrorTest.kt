/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.exception.UnauthorizedException
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import java8.nio.file.AccessDeniedException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.ftp.client.NegativeReplyCodeException
import me.zhanghai.android.files.provider.remote.RemoteFileSystemException
import me.zhanghai.android.files.provider.root.RootUnavailableException
import me.zhanghai.android.libarchive.ArchiveException
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.userauth.UserAuthException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import me.zhanghai.android.files.provider.sftp.client.ClientException as SftpClientException
import me.zhanghai.android.files.provider.smb.client.ClientException as SmbClientException

class FileErrorTest {
    // Как провайдеры: исключение библиотеки — причина FileSystemException с путём
    private fun wrapped(file: String, cause: Throwable): Throwable =
        FileSystemException(file, null, cause.message).apply { initCause(cause) }

    private fun smb(status: Long): SMBApiException = SMBApiException(status, SMB2MessageCommandCode.SMB2_WRITE, null)

    private fun reason(e: Throwable): FileErrorReason = e.toFileError().reason

    @Test
    fun noSpace() {
        // libcore: поток записи, errno — в тексте
        assertEquals(
            FileErrorReason.NO_SPACE,
            reason(wrapped("/storage/emulated/0/Download/a.bin", IOException("write failed: ENOSPC (No space left on device)"))),
        )
        assertEquals(FileErrorReason.NO_SPACE, reason(wrapped("/share/a.bin", SmbClientException(smb(0xC000007FL)))))
        assertEquals(
            FileErrorReason.NO_SPACE,
            reason(wrapped("/home/a.bin", SftpClientException(SFTPException(Response.StatusCode.QUOTA_EXCEEDED, "quota")))),
        )
        assertEquals(
            FileErrorReason.NO_SPACE,
            reason(NegativeReplyCodeException(552, "552 Exceeded storage allocation").toFileSystemException("/a.bin")),
        )
        assertEquals(FileErrorReason.NO_SPACE, reason(wrapped("/dav/a.bin", HttpException(507, "Insufficient Storage"))))
        // «Нет места» с путём — без имени: место кончилось не у файла
        assertNull(wrapped("/storage/emulated/0/a.bin", IOException("ENOSPC")).toFileError().fileName)
    }

    @Test
    fun busy_beforeAccessDenied() {
        // SMB отдаёт занятый файл как «нет доступа»
        val sharingViolation = SmbClientException(smb(0xC0000043L)).toFileSystemException("/share/Docs/report.xlsx")
        assertEquals(FileError(FileErrorReason.BUSY, "report.xlsx", null), sharingViolation.toFileError())
        assertEquals(
            FileErrorReason.BUSY,
            reason(wrapped("/storage/emulated/0/a.txt", IOException("open failed: EBUSY (Device or resource busy)"))),
        )
    }

    @Test
    fun authentication_beforeAccessDenied() {
        assertEquals(
            FileErrorReason.AUTHENTICATION,
            reason(NegativeReplyCodeException(530, "530 Login incorrect.").toFileSystemException("/")),
        )
        assertEquals(FileErrorReason.AUTHENTICATION, reason(SmbClientException(smb(0xC000006DL)).toFileSystemException("/")))
        assertEquals(FileErrorReason.AUTHENTICATION, reason(wrapped("/", UserAuthException("Exhausted auth methods"))))
        assertEquals(FileErrorReason.AUTHENTICATION, reason(wrapped("/", UnauthorizedException("Unauthorized"))))
    }

    @Test
    fun network() {
        assertEquals(FileErrorReason.NO_CONNECTION, reason(wrapped("/", UnknownHostException("nas"))))
        assertEquals(
            FileErrorReason.NO_CONNECTION,
            reason(wrapped("/", ConnectException("failed to connect: ECONNREFUSED (Connection refused)"))),
        )
        // noResponseError: IOException, причина — SocketTimeoutException
        val noResponse = IOException("No response from the server for 30 s", SocketTimeoutException("timeout"))
        assertEquals(FileErrorReason.NO_RESPONSE, reason(wrapped("/a.bin", noResponse)))
        assertEquals(FileErrorReason.CONNECTION_LOST, reason(wrapped("/a.bin", SocketException("Connection reset"))))
        assertEquals(
            FileErrorReason.CONNECTION_LOST,
            reason(wrapped("/a.bin", TransportException("Broken transport; encountered EOF"))),
        )
    }

    @Test
    fun noRoot() {
        val rootUnavailable = RootUnavailableException(RemoteFileSystemException("Root isn't available"))
        assertEquals(FileErrorReason.NO_ROOT, reason(rootUnavailable))
        assertEquals(FileErrorReason.NO_ROOT, reason(IOException(rootUnavailable)))
    }

    @Test
    fun fileName() {
        assertEquals(
            FileError(FileErrorReason.ACCESS_DENIED, "data", null),
            AccessDeniedException("/storage/emulated/0/Android/data").toFileError(),
        )
        assertEquals(
            FileError(FileErrorReason.NOT_FOUND, "a.txt", null),
            NoSuchFileException("/storage/emulated/0/Download/a.txt").toFileError(),
        )
        assertEquals("Photos", FileAlreadyExistsException("/sdcard/Photos/").toFileError().fileName)
        assertEquals(
            FileError(FileErrorReason.INVALID_NAME, "a:b.txt", null),
            InvalidFileNameException("/mnt/usb/a:b.txt", null, "bad name").toFileError(),
        )
        // Корень — без имени
        assertNull(AccessDeniedException("/").toFileError().fileName)
        assertEquals(
            FileError(FileErrorReason.READ_ONLY, null, null),
            ReadOnlyFileSystemException("/storage/emulated/0/a.zip").toFileError(),
        )
    }

    @Test
    fun archive() {
        val damaged = ArchiveException(-30, "Truncated input file", null)
        assertEquals(FileErrorReason.ARCHIVE, reason(wrapped("/storage/emulated/0/a.zip", damaged)))
    }

    @Test
    fun other_systemMessageWithoutPath() {
        // FTP 451 — общая ошибка: ответ сервера, без пути
        assertEquals(
            FileError(FileErrorReason.OTHER, null, "451 Local error in processing"),
            NegativeReplyCodeException(451, "451 Local error in processing").toFileSystemException("/dir/a").toFileError(),
        )
        assertEquals(
            "read: Input/output error",
            FileSystemException("/storage/emulated/0/a.txt", null, "read: Input/output error").toFileError().systemMessage,
        )
        // Длинный ответ — одной строкой, обрезан
        val long = IOException("x".repeat(150) + "\n" + "y".repeat(150)).toFileError().systemMessage!!
        assertEquals(200, long.length)
        assertEquals(' ', long[150])
    }

    @Test
    fun other_bugWithoutMessage() {
        // У ошибки кода сообщение не для людей — «Неожиданная ошибка»
        assertEquals(
            FileError(FileErrorReason.OTHER, null, null),
            NullPointerException("Attempt to invoke virtual method on a null object reference").toFileError(),
        )
        assertNull(IOException().toFileError().systemMessage)
    }
}
