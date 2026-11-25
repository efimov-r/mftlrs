/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import java8.nio.file.Path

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