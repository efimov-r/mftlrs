/*
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.ftp.client

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import java.io.IOException
import java.net.SocketException

class NegativeReplyCodeException(
    val replyCode: Int,
    replyString: String
) : IOException(replyString) {
    fun toFileSystemException(file: String?, other: String? = null): FileSystemException =
        when (replyCode) {
            FTPReply.NOT_LOGGED_IN, FTPReply.NEED_ACCOUNT_FOR_STORING_FILES ->
                AccessDeniedException(file, other, message)
            FTPReply.FILE_UNAVAILABLE -> NoSuchFileException(file, other, message)
            // 553 "file name not allowed" isn't told apart: vsftpd replies so when it has no permission to write.
            else -> FileSystemException(file, other, message)
        }.apply { initCause(this@NegativeReplyCodeException) }
}

internal fun FTPClient.createNegativeReplyCodeException() =
    NegativeReplyCodeException(replyCode, replyString)

internal fun FTPClient.throwNegativeReplyCodeException(): Nothing {
    throw createNegativeReplyCodeException()
}

// The server failed to send the whole file. 426 is a lost data connection, and people should see it as such. Not for
// uploads: pyftpdlib also replies 426 with the reason of a failed write, which would be hidden then.
internal fun FTPClient.createReadException(): IOException {
    val exception = createNegativeReplyCodeException()
    return if (replyCode == FTPReply.TRANSFER_ABORTED) {
        SocketException(exception.message).apply { initCause(exception) }
    } else {
        exception
    }
}
