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

val Path.archiveFile: Path
    get() {
        this as? ArchivePath ?: throw ProviderMismatchException(toString())
        return fileSystem.archiveFile
    }

// The file outside of all archives that holds the path: an archive may be inside another one. The path itself if it
// isn't in an archive.
val Path.outermostFile: Path
    get() = generateSequence(this) { path -> if (path.isArchivePath) path.archiveFile else null }.last()

fun Path.archiveRefresh() {
    this as? ArchivePath ?: throw ProviderMismatchException(toString())
    fileSystem.refresh()
}

fun Path.createArchiveRootPath(): Path =
    ArchiveFileSystemProvider.getOrNewFileSystem(this).rootDirectory
