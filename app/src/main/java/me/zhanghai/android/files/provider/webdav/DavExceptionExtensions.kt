/*
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.webdav

import at.bitfire.dav4jvm.exception.ConflictException
import at.bitfire.dav4jvm.exception.DavException
import at.bitfire.dav4jvm.exception.ForbiddenException
import at.bitfire.dav4jvm.exception.NotFoundException
import at.bitfire.dav4jvm.exception.UnauthorizedException
import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.provider.common.DelegateOutputStream
import me.zhanghai.android.files.provider.webdav.client.DavIOException
import java.io.IOException
import java.io.OutputStream

fun DavException.toFileSystemException(
    file: String?,
    other: String? = null
): FileSystemException {
    return when (this) {
        // Причина — исключение сети (таймаут, отказ): по нему форма сервера объясняет ошибку. Внутри apply «cause» —
        // причина нового исключения (null), поэтому — явно
        is DavIOException ->
            return FileSystemException(file, other, message).apply { initCause(this@toFileSystemException.cause) }
        is UnauthorizedException, is ForbiddenException ->
            AccessDeniedException(file, other, message)
        is NotFoundException -> NoSuchFileException(file, other, message)
        else -> FileSystemException(file, other, message)
    }.apply { initCause(this@toFileSystemException) }
}

// Для PUT и MKCOL: 409 — нет папки, в которой создаём (RFC 4918, 9.3.1 и 9.7.1), а не «уже существует»
fun DavException.toFileSystemExceptionForCreate(file: String?): FileSystemException =
    if (this is ConflictException) {
        NoSuchFileException(file, null, message).apply { initCause(this@toFileSystemExceptionForCreate) }
    } else {
        toFileSystemException(file)
    }

// Отказ сервера приходит в конце загрузки, из close(), и это DavException — не IOException, которую ждут от потока:
// без замены её не поймали бы ни окно ошибки, ни удаление недописанного файла
internal class FileSystemExceptionOutputStream(
    outputStream: OutputStream,
    private val file: String,
) : DelegateOutputStream(outputStream) {
    @Throws(IOException::class)
    override fun close() {
        try {
            super.close()
        } catch (e: DavException) {
            throw e.toFileSystemExceptionForCreate(file)
        }
    }
}
