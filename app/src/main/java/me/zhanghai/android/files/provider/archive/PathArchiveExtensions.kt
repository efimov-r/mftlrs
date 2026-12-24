/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.archive

import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException
import java.io.IOException

fun Path.archiveAddPassword(password: String) {
    this as? ArchivePath ?: throw ProviderMismatchException(toString())
    fileSystem.addPassword(password)
}

// Returns whether the password fits this file; if so, the archive keeps it.
@Throws(IOException::class)
fun Path.archiveTryPassword(password: String): Boolean {
    this as? ArchivePath ?: throw ProviderMismatchException(toString())
    try {
        fileSystem.checkPasswords(this, listOf(password))
    } catch (e: ArchivePasswordRequiredException) {
        return false
    }
    fileSystem.addPassword(password)
    return true
}

// Throws ArchivePasswordRequiredException if this file is protected and no password the archive has got fits it.
@Throws(IOException::class)
fun Path.archiveCheckPassword() {
    this as? ArchivePath ?: throw ProviderMismatchException(toString())
    fileSystem.checkPasswords(this)
}

val Path.archiveFile: Path
    get() {
        this as? ArchivePath ?: throw ProviderMismatchException(toString())
        return fileSystem.archiveFile
    }

fun Path.archiveRefresh() {
    this as? ArchivePath ?: throw ProviderMismatchException(toString())
    fileSystem.refresh()
}

fun Path.createArchiveRootPath(): Path =
    ArchiveFileSystemProvider.getOrNewFileSystem(this).rootDirectory
