/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import android.content.Context
import android.system.ErrnoException
import androidx.annotation.StringRes
import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.exception.UnauthorizedException
import com.hierynomus.mssmb2.SMBApiException
import java8.nio.file.AccessDeniedException
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.TEMPORARY_NAME_PREFIX
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.NetworkFailure
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.common.UnknownServerException
import me.zhanghai.android.files.provider.common.causeChain
import me.zhanghai.android.files.provider.common.messageHas
import me.zhanghai.android.files.provider.common.networkFailure
import me.zhanghai.android.files.provider.ftp.client.CertificateRejectedException
import me.zhanghai.android.files.provider.ftp.client.NegativeReplyCodeException
import me.zhanghai.android.files.provider.ftp.client.certificateRejectedException
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.provider.root.ClosedFolderProblem
import me.zhanghai.android.files.provider.root.RootUnavailableException
import me.zhanghai.android.files.provider.sftp.client.HostKeyChangedException
import me.zhanghai.android.files.provider.sftp.client.SshAlgorithmsMismatchException
import me.zhanghai.android.files.provider.sftp.client.hostKeyChangedMessage
import me.zhanghai.android.libarchive.ArchiveException
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.userauth.UserAuthException
import org.apache.commons.net.ftp.FTPReply
import java.io.IOException
import java.net.HttpURLConnection
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

// Понятная причина ошибки с файлом вместо сырого java.io… — везде, где ошибку показывают: операции, список папки,
// «Свойства», просмотр картинок, текстовый редактор. Причина — по цепочке исключений; имя файла — там, где оно что-то
// говорит. Чего нет в словаре — OTHER: ответ системы без имени класса; в журнале такие помечены «без понятной причины» —
// по ним словарь пополняется
enum class FileErrorReason(@StringRes val textRes: Int, val hasFileName: Boolean = false) {
    // Закрытые папки через Shizuku или root (ClosedFolderProblem)
    SHIZUKU_STOPPED(R.string.file_error_shizuku_stopped),
    SHIZUKU_NOT_INSTALLED(R.string.file_error_shizuku_not_installed),
    SHIZUKU_DENIED(R.string.file_error_shizuku_denied),
    NO_ROOT(R.string.file_error_no_root),
    CLOSED_FOLDERS(R.string.file_error_closed_folders),
    NO_SPACE(R.string.file_error_no_space),
    READ_ONLY(R.string.file_error_read_only),
    TOO_LARGE(R.string.file_error_too_large, hasFileName = true),
    BUSY(R.string.file_error_busy, hasFileName = true),
    SERVER_REMOVED(R.string.file_error_server_removed),
    AUTHENTICATION(R.string.file_error_authentication),
    NO_CONNECTION(R.string.file_error_no_connection),
    NO_RESPONSE(R.string.file_error_no_response),
    CONNECTION_LOST(R.string.file_error_connection_lost),
    ACCESS_DENIED(R.string.file_error_access_denied, hasFileName = true),
    NOT_FOUND(R.string.file_error_not_found, hasFileName = true),
    ALREADY_EXISTS(R.string.file_error_already_exists, hasFileName = true),
    INVALID_NAME(R.string.file_error_invalid_name, hasFileName = true),
    NOT_EMPTY(R.string.file_error_not_empty, hasFileName = true),
    ARCHIVE(R.string.file_error_archive),
    DAMAGED(R.string.file_error_damaged),
    UNSUPPORTED(R.string.file_error_unsupported),
    IO(R.string.file_error_io),
    OTHER(R.string.file_error_unexpected),
}

// systemMessage — только у OTHER и только у IOException: у ошибки кода (NullPointerException…) сообщение не для людей
data class FileError(val reason: FileErrorReason, val fileName: String?, val systemMessage: String?)

fun Throwable.toFileError(): FileError {
    val chain = causeChain()
    val reason = chain.fileErrorReason()
    val fileName = if (reason.hasFileName) chain.fileName() else null
    val systemMessage = if (reason == FileErrorReason.OTHER && this is IOException) chain.systemMessage() else null
    return FileError(reason, fileName, systemMessage)
}

// Для окна ошибки, где файл (path) уже на карточке: причина без имени — о нём. Нет доступа к папке назначения или её
// уже нет — с именем папки. В ошибке два пути (откуда и куда) — кто виноват, не понять: без имени
fun Throwable.toFileError(path: String?, targetDirectory: String?): FileError {
    val error = toFileError()
    val exception = causeChain().firstNotNullOfOrNull { e -> (e as? FileSystemException)?.takeIf { it.file != null } }
    if (!error.reason.hasFileName || exception == null) return error

    val file = exception.file.trimEnd('/')
    val directory = targetDirectory?.trimEnd('/')
    val fileName = when {
        exception.otherFile != null || file == path?.trimEnd('/') -> null
        directory == null || (file != directory && file.substringBeforeLast('/') != directory) -> error.fileName
        error.reason == FileErrorReason.ACCESS_DENIED || error.reason == FileErrorReason.NOT_FOUND ->
            directory.lastName()
        else -> null // занят, слишком большой, имя не подходит — о самом файле, а не о папке
    }
    return error.copy(fileName = fileName)
}

// Для итоговой ошибки операции, которая создаёт файл (createdFile — архив): к нему нет доступа или его «нет» — дело в
// папке, с её именем. Ошибки остальных файлов — как обычно
fun Throwable.toFileError(createdFile: String): FileError {
    val error = toFileError()
    val file = causeChain().firstNotNullOfOrNull { (it as? FileSystemException)?.file }
    val isDirectoryError = error.reason == FileErrorReason.ACCESS_DENIED || error.reason == FileErrorReason.NOT_FOUND
    if (file != createdFile || !isDirectoryError) return error
    return error.copy(fileName = createdFile.substringBeforeLast('/').lastName())
}

// «Нет доступа: “data”», «Ошибка: 550 Quota limit reached», «Неожиданная ошибка»
fun FileError.getText(context: Context): String {
    val text = if (reason == FileErrorReason.OTHER && systemMessage != null) {
        context.getString(R.string.file_error_other_format, systemMessage)
    } else {
        context.getString(reason.textRes)
    }
    return if (fileName != null) context.getString(R.string.file_error_with_name_format, text, fileName) else text
}

// Причина на экране, где файл или папка уже названы, — без имени. Смена ключа сервера SFTP и неподтверждённый сертификат
// FTPS — свой текст: в нём сказано, что делать, у FileError для них только «Не удалось соединиться с сервером»
internal fun Throwable.errorText(context: Context): String =
    hostKeyChangedMessage()
        ?: certificateRejectedException()?.userMessage
        ?: toFileError().copy(fileName = null).getText(context)

// Числа Linux (asm-generic) — одни на arm, arm64, x86 и x86_64; не OsConstants: их в unit-тестах JVM не прочитать
private const val EPERM = 1
private const val EIO = 5
private const val EBUSY = 16
private const val ETXTBSY = 26
private const val EFBIG = 27
private const val ENOSPC = 28
private const val EROFS = 30
private const val ENAMETOOLONG = 36
private const val EDQUOT = 122

// https://learn.microsoft.com/openspecs/windows_protocols/ms-erref/596a1078-e883-4972-9bbc-49e60bebca55
private val SMB_NO_SPACE = setOf(
    0xC000007FL, // STATUS_DISK_FULL
    0xC0000044L, // STATUS_QUOTA_EXCEEDED
    0xC0000802L, // STATUS_DISK_QUOTA_EXCEEDED
)
private const val SMB_STATUS_FILE_TOO_LARGE = 0xC0000904L
private val SMB_BUSY = setOf(
    0xC0000043L, // STATUS_SHARING_VIOLATION
    0xC0000054L, // STATUS_FILE_LOCK_CONFLICT
    0xC0000055L, // STATUS_LOCK_NOT_GRANTED
)
private val SMB_AUTHENTICATION = setOf(
    0xC000006AL, // STATUS_WRONG_PASSWORD
    0xC000006DL, // STATUS_LOGON_FAILURE
    0xC000006EL, // STATUS_ACCOUNT_RESTRICTION
    0xC0000071L, // STATUS_PASSWORD_EXPIRED
    0xC0000072L, // STATUS_ACCOUNT_DISABLED
    0xC0000234L, // STATUS_ACCOUNT_LOCKED_OUT
)
private val SMB_INVALID_NAME = setOf(
    0xC0000033L, // STATUS_OBJECT_NAME_INVALID
    0xC0000106L, // STATUS_NAME_TOO_LONG
)

// Общая память Android и карты памяти такие имена не принимают; «/» — разделитель, в имени его не бывает
private const val SHARED_STORAGE_REFUSED_CHARACTERS = "\"*:<>?\\|"

private const val RESTORECON_FUNCTION = "selinux_android_restorecon" // EIO у неё — «причина неизвестна» (Syscall)

private const val HTTP_INSUFFICIENT_STORAGE = 507

private const val MAX_MESSAGE_LENGTH = 200

// Первое совпадение сверху. «Нет места», «занято» и «вход не принят» провайдеры отдают общей ошибкой или «нет
// доступа» (SMB: занятый файл — AccessDeniedException) — их ищем по кодам раньше типов
internal fun List<Throwable>.fileErrorReason(): FileErrorReason {
    fun has(predicate: (Throwable) -> Boolean): Boolean = any(predicate)
    val errnos = mapNotNull { it.errno() }
    val smbStatuses = mapNotNull { (it as? SMBApiException)?.statusCode }
    val sftpStatuses = mapNotNull { (it as? SFTPException)?.statusCode }
    val ftpReplies = mapNotNull { (it as? NegativeReplyCodeException)?.replyCode }
    val httpCodes = mapNotNull { (it as? HttpException)?.code }
    val network = networkFailure()
    val closedFolderProblem = closedFolderProblem()
    return when {
        has { it is FileContentException } -> FileErrorReason.DAMAGED // причиной у неё — что угодно из разбора
        closedFolderProblem != null -> closedFolderProblem.errorReason
        ENOSPC in errnos || EDQUOT in errnos || messageHas("ENOSPC", "EDQUOT") ||
            smbStatuses.any { it in SMB_NO_SPACE } ||
            Response.StatusCode.NO_SPACE_ON_FILESYSTEM in sftpStatuses ||
            Response.StatusCode.QUOTA_EXCEEDED in sftpStatuses ||
            FTPReply.INSUFFICIENT_STORAGE in ftpReplies || FTPReply.STORAGE_ALLOCATION_EXCEEDED in ftpReplies ||
            HTTP_INSUFFICIENT_STORAGE in httpCodes -> FileErrorReason.NO_SPACE
        has { it is ReadOnlyFileSystemException } || EROFS in errnos || messageHas("EROFS") ->
            FileErrorReason.READ_ONLY
        EFBIG in errnos || messageHas("EFBIG") || SMB_STATUS_FILE_TOO_LARGE in smbStatuses ||
            HttpURLConnection.HTTP_ENTITY_TOO_LARGE in httpCodes -> FileErrorReason.TOO_LARGE
        EBUSY in errnos || ETXTBSY in errnos || messageHas("EBUSY", "ETXTBSY") ||
            smbStatuses.any { it in SMB_BUSY } ||
            Response.StatusCode.LOCK_CONFLICT in sftpStatuses ||
            Response.StatusCode.BYTE_RANGE_LOCK_CONFLICT in sftpStatuses -> FileErrorReason.BUSY
        has { it is UnknownServerException } -> FileErrorReason.SERVER_REMOVED
        has { it is UserAuthException || it is UnauthorizedException } ||
            smbStatuses.any { it in SMB_AUTHENTICATION } || FTPReply.NOT_LOGGED_IN in ftpReplies ||
            HttpURLConnection.HTTP_UNAUTHORIZED in httpCodes -> FileErrorReason.AUTHENTICATION
        // Ключ, сертификат, алгоритмы — подробности на странице хранилища (↻)
        has {
            it is HostKeyChangedException || it is SshAlgorithmsMismatchException ||
                it is CertificateRejectedException || it is CertificateException ||
                it is CertPathValidatorException || it is SSLPeerUnverifiedException
        } || network == NetworkFailure.HOST_NOT_FOUND || network == NetworkFailure.REFUSED ->
            FileErrorReason.NO_CONNECTION
        network == NetworkFailure.NO_RESPONSE -> FileErrorReason.NO_RESPONSE
        network == NetworkFailure.CONNECTION_LOST -> FileErrorReason.CONNECTION_LOST
        // До «нет доступа»: на недопустимое имя файла общая память отвечает EPERM, а не ошибкой имени
        EPERM in errnos && has { it is AccessDeniedException && it.hasRefusedName() } -> FileErrorReason.INVALID_NAME
        has { it is AccessDeniedException } -> FileErrorReason.ACCESS_DENIED
        has { it is NoSuchFileException } -> FileErrorReason.NOT_FOUND
        has { it is FileAlreadyExistsException } -> FileErrorReason.ALREADY_EXISTS
        has { it is InvalidFileNameException } || ENAMETOOLONG in errnos || messageHas("ENAMETOOLONG") ||
            smbStatuses.any { it in SMB_INVALID_NAME } -> FileErrorReason.INVALID_NAME
        has { it is DirectoryNotEmptyException } -> FileErrorReason.NOT_EMPTY
        has { it is ArchiveException } -> FileErrorReason.ARCHIVE
        has { it is UnsupportedOperationException } -> FileErrorReason.UNSUPPORTED
        has { it.errno() == EIO && (it as? SyscallException)?.functionName != RESTORECON_FUNCTION } ||
            messageHas("EIO (") -> FileErrorReason.IO
        else -> FileErrorReason.OTHER
    }
}

private fun List<Throwable>.closedFolderProblem(): ClosedFolderProblem? =
    firstNotNullOfOrNull { (it as? RootUnavailableException)?.problem }

// Чем помочь на экране папки — кнопка (FileListContent)
internal fun Throwable.closedFolderProblem(): ClosedFolderProblem? = causeChain().closedFolderProblem()

internal val ClosedFolderProblem.errorReason: FileErrorReason
    get() = when (this) {
        ClosedFolderProblem.SHIZUKU_STOPPED -> FileErrorReason.SHIZUKU_STOPPED
        ClosedFolderProblem.SHIZUKU_NOT_INSTALLED -> FileErrorReason.SHIZUKU_NOT_INSTALLED
        ClosedFolderProblem.SHIZUKU_DENIED -> FileErrorReason.SHIZUKU_DENIED
        ClosedFolderProblem.ROOT_DENIED -> FileErrorReason.NO_ROOT
        ClosedFolderProblem.LAUNCH_FAILED -> FileErrorReason.CLOSED_FOLDERS
    }

private fun Throwable.errno(): Int? =
    when (this) {
        is SyscallException -> errno
        is ErrnoException -> errno
        else -> null
    }

// Два пути — это переименование: не принято новое имя
private fun FileSystemException.hasRefusedName(): Boolean =
    (otherFile ?: file)?.lastName().orEmpty().any { it in SHARED_STORAGE_REFUSED_CHARACTERS || it.isISOControl() }

// Имя из пути, к которому провайдер привязал ошибку: «/storage/emulated/0/Android/data» → «data». Временный файл
// замены (FileReplacement) — без имени: оно ничего не говорит
private fun List<Throwable>.fileName(): String? =
    firstNotNullOfOrNull { (it as? FileSystemException)?.file }
        ?.lastName()
        ?.takeUnless { it.startsWith(TEMPORARY_NAME_PREFIX) }

private fun String.lastName(): String? =
    trimEnd('/')
        .substringAfterLast('/')
        .takeIf { it.isNotEmpty() }

// Ответ системы или сервера: у FileSystemException — причина без пути (сообщение начинается с пути)
private fun List<Throwable>.systemMessage(): String? =
    mapNotNull { e -> (if (e is FileSystemException) e.reason else e.message)?.takeIf { it.isNotBlank() } }
        .lastOrNull()
        ?.replace('\n', ' ')
        ?.take(MAX_MESSAGE_LENGTH)
