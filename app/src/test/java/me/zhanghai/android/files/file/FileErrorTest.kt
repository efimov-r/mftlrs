/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.exception.UnauthorizedException
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.common.SMBRuntimeException
import java8.nio.file.AccessDeniedException
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.common.UnknownServerException
import me.zhanghai.android.files.provider.ftp.client.NegativeReplyCodeException
import me.zhanghai.android.files.provider.remote.RemoteFileSystemException
import me.zhanghai.android.files.provider.root.ClosedFolderProblem
import me.zhanghai.android.files.provider.root.RootUnavailableException
import me.zhanghai.android.libarchive.ArchiveException
import net.schmizz.concurrent.Promise
import net.schmizz.sshj.common.LoggerFactory
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.userauth.UserAuthException
import org.apache.commons.net.ftp.FTPConnectionClosedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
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

    // Закладка на сервер, которого в хранилищах уже нет. FTP и WebDAV бросают её саму, SMB и SFTP — причиной своей
    @Test
    fun serverRemoved() {
        val unknownServer = UnknownServerException("user@nas")
        assertEquals(FileErrorReason.SERVER_REMOVED, reason(unknownServer))
        assertEquals(FileErrorReason.SERVER_REMOVED, reason(SmbClientException(unknownServer).toFileSystemException("/")))
        assertEquals(FileErrorReason.SERVER_REMOVED, reason(wrapped("/home", SftpClientException(unknownServer))))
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
        // OkHttp: сервер закрыл соединение посреди скачивания
        assertEquals(
            FileErrorReason.CONNECTION_LOST,
            reason(wrapped("/a.bin", ProtocolException("unexpected end of stream"))),
        )
        // commons-net: сервер FTP закрыл управляющее соединение
        assertEquals(
            FileErrorReason.CONNECTION_LOST,
            reason(FTPConnectionClosedException("Connection closed without indication.")),
        )
        // smbj: соединение оборвалось посреди операции, и общие папки уже закрыты
        assertEquals(
            FileErrorReason.CONNECTION_LOST,
            reason(wrapped("/share/a.bin", SmbClientException(SMBRuntimeException("DiskShare has already been closed")))),
        )
    }

    // Настоящий таймаут sshj: сервер SFTP не ответил на запрос. Своё исключение, а TimeoutException — причиной
    @Test
    fun sftpRequestTimeout_isNoResponse() {
        val promise = Promise<Response, SFTPException>("sftp / 1", SFTPException.chainer, LoggerFactory.DEFAULT)
        val timeout = assertThrows(SFTPException::class.java) { promise.retrieve(1, TimeUnit.MILLISECONDS) }

        assertEquals(FileErrorReason.NO_RESPONSE, reason(wrapped("/a.bin", SftpClientException(timeout))))
    }

    @Test
    fun closedFolders() {
        fun reasonOf(problem: ClosedFolderProblem) = reason(RootUnavailableException(problem))
        assertEquals(FileErrorReason.SHIZUKU_STOPPED, reasonOf(ClosedFolderProblem.SHIZUKU_STOPPED))
        assertEquals(FileErrorReason.SHIZUKU_NOT_INSTALLED, reasonOf(ClosedFolderProblem.SHIZUKU_NOT_INSTALLED))
        assertEquals(FileErrorReason.SHIZUKU_DENIED, reasonOf(ClosedFolderProblem.SHIZUKU_DENIED))
        assertEquals(FileErrorReason.NO_ROOT, reasonOf(ClosedFolderProblem.ROOT_DENIED))
        assertEquals(FileErrorReason.CLOSED_FOLDERS, reasonOf(ClosedFolderProblem.LAUNCH_FAILED))
    }

    // Процесс умер посреди вызова: причина — ошибка IPC, сверху — ошибка операции
    @Test
    fun closedFolders_insideOtherErrors() {
        val stopped = RootUnavailableException(
            ClosedFolderProblem.SHIZUKU_STOPPED, RemoteFileSystemException("Remote process has died")
        )
        assertEquals(FileErrorReason.SHIZUKU_STOPPED, reason(IOException(stopped)))
        assertEquals(ClosedFolderProblem.SHIZUKU_STOPPED, IOException(stopped).closedFolderProblem())
        assertNull(IOException("ENOSPC").closedFolderProblem())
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
    fun invalidName() {
        // SMB: имя не принял сервер — общая ошибка с кодом
        val refused = SmbClientException(smb(0xC0000033L)).toFileSystemException("/share/a:b.txt")
        assertEquals(FileError(FileErrorReason.INVALID_NAME, "a:b.txt", null), refused.toFileError())
        assertEquals(FileErrorReason.INVALID_NAME, reason(wrapped("/share/a.txt", SmbClientException(smb(0xC0000106L)))))
        assertEquals(
            FileErrorReason.INVALID_NAME,
            reason(wrapped("/storage/emulated/0/a.txt", IOException("open failed: ENAMETOOLONG (File name too long)"))),
        )
        // «:» в имени без EPERM (общая память) — обычный отказ в доступе. Сам EPERM здесь не проверить, как и EIO ниже
        assertEquals(FileErrorReason.ACCESS_DENIED, reason(AccessDeniedException("/data/a:b.txt")))
        // FTP 553 — не об имени: vsftpd отвечает так и без права записи. Ответ сервера — как есть
        assertEquals(
            FileError(FileErrorReason.OTHER, null, "553 Could not create file."),
            NegativeReplyCodeException(553, "553 Could not create file.").toFileSystemException("/dir/a").toFileError(),
        )
    }

    @Test
    fun archive() {
        val damaged = ArchiveException(-30, "Truncated input file", null)
        assertEquals(FileErrorReason.ARCHIVE, reason(wrapped("/storage/emulated/0/a.zip", damaged)))
    }

    @Test
    fun notEmpty() {
        assertEquals(
            FileError(FileErrorReason.NOT_EMPTY, "Photos", null),
            DirectoryNotEmptyException("/sdcard/Photos").toFileError(),
        )
    }

    @Test
    fun unsupported() {
        // Ссылка на FTP: операция заворачивает UnsupportedOperationException в IOException
        val e = UnsupportedOperationException("Cannot copy symbolic links")
        assertEquals(FileError(FileErrorReason.UNSUPPORTED, null, null), IOException(e.message, e).toFileError())
        assertEquals(FileErrorReason.UNSUPPORTED, reason(IOException(null, UnsupportedOperationException())))
    }

    @Test
    fun io() {
        // По номеру (SyscallException) здесь не проверить: ей нужна нативная библиотека
        assertEquals(
            FileErrorReason.IO,
            reason(wrapped("/storage/1234-5678/a.txt", IOException("read failed: EIO (I/O error)"))),
        )
        assertEquals(FileErrorReason.OTHER, reason(FileSystemException("/sdcard/EIO.txt", null, "read: failed")))
    }

    // Окно ошибки: файл — на карточке
    private val source = "/storage/emulated/0/Documents/a.txt"
    private val target = "/storage/emulated/0/Download"

    private fun nameOnCard(e: Throwable): String? = e.toFileError(source, target).fileName

    @Test
    fun onCard_sourceWithoutName() {
        assertEquals(
            FileError(FileErrorReason.ACCESS_DENIED, null, null),
            AccessDeniedException(source).toFileError(source, target),
        )
        assertNull(nameOnCard(NoSuchFileException(source)))
        assertNull(DirectoryNotEmptyException("/sdcard/Photos").toFileError("/sdcard/Photos", null).fileName)
    }

    @Test
    fun onCard_targetDirectoryByName() {
        assertEquals("Download", nameOnCard(AccessDeniedException("$target/a.txt")))
        assertEquals("Download", nameOnCard(NoSuchFileException("$target/a.txt")))
        assertEquals("Download", nameOnCard(AccessDeniedException(target)))
        assertEquals("Download", nameOnCard(AccessDeniedException("$target/.mftlrs-tmp-0a1b2c3d.txt")))
        assertEquals("Download", nameOnCard(IOException("wrapped", AccessDeniedException("$target/a.txt"))))
        assertEquals("Download", AccessDeniedException("$target/new").toFileError(null, "$target/").fileName)
        // Корень — без имени
        assertNull(AccessDeniedException("/a.txt").toFileError(source, "/").fileName)
    }

    @Test
    fun onCard_aboutTheFileItself() {
        // Путь — в папке назначения, но причина в файле, а не в папке
        assertNull(nameOnCard(InvalidFileNameException("$target/a:b.txt")))
        assertNull(nameOnCard(SmbClientException(smb(0xC0000043L)).toFileSystemException("$target/a.txt")))
    }

    @Test
    fun onCard_twoPaths() {
        // Откуда и куда в одной ошибке: кто виноват, не понять
        assertNull(nameOnCard(AccessDeniedException(source, "$target/a.txt", null)))
        assertEquals(
            FileError(FileErrorReason.ALREADY_EXISTS, null, null),
            FileAlreadyExistsException("/sdcard/old.txt", "/sdcard/new.txt", null).toFileError("/sdcard/old.txt", null),
        )
    }

    @Test
    fun onCard_anotherFile() {
        assertEquals("b.zip", nameOnCard(AccessDeniedException("/storage/emulated/0/Backup/b.zip")))
    }

    @Test
    fun temporaryNameIsNeverShown() {
        val e = AccessDeniedException("$target/.mftlrs-tmp-0a1b2c3d.txt")
        assertEquals(FileError(FileErrorReason.ACCESS_DENIED, null, null), e.toFileError())
        // Папка назначения записана иначе, чем в ошибке
        assertNull(e.toFileError(source, "/sdcard/Download").fileName)
    }

    @Test
    fun onCard_reasonWithoutName() {
        assertEquals(
            FileError(FileErrorReason.NO_SPACE, null, null),
            wrapped("$target/a.txt", IOException("write failed: ENOSPC")).toFileError(source, target),
        )
    }

    @Test
    fun createdFile_directoryByName() {
        val archive = "$target/src.zip"
        assertEquals(
            FileError(FileErrorReason.ACCESS_DENIED, "Download", null),
            AccessDeniedException(archive).toFileError(archive),
        )
        assertEquals("Download", NoSuchFileException(archive).toFileError(archive).fileName)
        // Дело в самом архиве или в исходном файле, пусть он и в той же папке, — их имя
        assertEquals("src.zip", FileAlreadyExistsException(archive).toFileError(archive).fileName)
        assertEquals("src", AccessDeniedException("$target/src").toFileError(archive).fileName)
        // Корень — без имени
        assertNull(AccessDeniedException("/src.zip").toFileError("/src.zip").fileName)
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
