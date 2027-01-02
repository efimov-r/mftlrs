/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2027.
 */

package me.zhanghai.android.files.provider.ftp

import java8.nio.file.Path
import me.zhanghai.android.files.provider.ftp.client.Authority
import java.io.IOException
import java.net.SocketException

fun Authority.createFtpRootPath(): Path =
    FtpFileSystemProvider.getOrNewFileSystem(this).rootDirectory

/**
 * Check that a file on an FTP server was read completely, where its [fileSize] is known anyway. The final
 * reply isn't enough: something between us and the server (a VPN, a tunnel) may take the whole file, so
 * that the server reports success, and then lose the connection to us. More than [fileSize] isn't an error,
 * the file may have been appended to. Other protocols tell the end of a file from a lost connection.
 */
@Throws(IOException::class)
internal fun Path.checkFtpReadSize(readSize: Long, fileSize: Long) {
    if (isFtpPath && readSize < fileSize) {
        throw SocketException("Received $readSize of $fileSize bytes")
    }
}
