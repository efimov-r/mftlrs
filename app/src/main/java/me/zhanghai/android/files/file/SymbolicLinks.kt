/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import java8.nio.file.Path
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.sftp.isSftpPath
import me.zhanghai.android.files.provider.smb.isSmbPath
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.util.valueCompat
import java.io.File

// Можно ли создать ссылку по этому пути. Нельзя: архив, SAF, content, FTP, WebDAV и тома хранилищ (папка
// пользователя, SD-карта, USB — FUSE, vfat/exFAT). SMB зависит от сервера — считается «можно»
val Path.supportsSymbolicLinks: Boolean
    get() = when {
        isLinuxPath -> !File(toString()).isInsideAny(StorageVolumeListLiveData.valueCompat.map { it.pathFileCompat })
        isSftpPath || isSmbPath -> true
        else -> false
    }

internal fun File.isInsideAny(directories: List<File>): Boolean = directories.any { startsWith(it) }

// Полный путь цели ссылки: относительная строка — от папки ссылки, абсолютная — как есть
fun Path.resolveSymbolicLinkTarget(target: String): Path {
    val parent = parent ?: return fileSystem.getPath(target).normalize()
    return parent.resolve(target).normalize()
}

val FileItem.isBrokenSymbolicLink: Boolean
    get() = attributesNoFollowLinks.isSymbolicLink && isSymbolicLinkBroken

// Путь цели у рабочей ссылки, null — не ссылка или битая
val FileItem.symbolicLinkTargetPath: Path?
    get() {
        val target = symbolicLinkTarget ?: return null
        if (isSymbolicLinkBroken) return null
        return path.resolveSymbolicLinkTarget(target)
    }

// Путь, откуда читать содержимое: у рабочей ссылки — цель
val FileItem.contentPath: Path
    get() = symbolicLinkTargetPath ?: path