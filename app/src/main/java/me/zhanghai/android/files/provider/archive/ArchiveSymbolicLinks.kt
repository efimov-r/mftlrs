/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive

import java8.nio.file.FileSystemLoopException
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import java8.nio.file.Path
import me.zhanghai.android.files.provider.archive.archiver.ReadArchive
import java.io.IOException

// Сколько ссылок подряд проходим, дальше — петля; как MAXSYMLINKS в Linux
private const val MAX_SYMBOLIC_LINK_FOLLOWS = 40

// Ссылка в архиве ведёт наружу: цель абсолютная или «..» уходит выше корня архива. Наружу не переходим — в архиве
// такая цель не прочитать. От NoSuchFileException: для остального кода ссылка просто битая
class ArchiveSymbolicLinkOutsideException(file: String, val target: String) :
    NoSuchFileException(file, null, "Symbolic link target is outside the archive: $target")

// Настоящий путь записи в архиве, как в Linux: ссылки в промежуточных частях пути разрешаются всегда, в последней —
// при followLinks. Цель — строка от папки ссылки. Нет записи — NoSuchFileException, цель наружу —
// ArchiveSymbolicLinkOutsideException, больше 40 ссылок подряд — FileSystemLoopException
@Throws(IOException::class)
internal fun resolveArchiveEntryPath(
    path: Path,
    followLinks: Boolean,
    getEntry: (Path) -> ReadArchive.Entry?,
): Path {
    val absolutePath = path.toAbsolutePath()
    val root = absolutePath.root ?: throw NoSuchFileException(path.toString())
    val names = ArrayDeque<Path>()
    for (i in 0 until absolutePath.nameCount) {
        names.addLast(absolutePath.getName(i))
    }
    var current = root
    var followCount = 0
    var lastTarget: String? = null // цель последней пройденной ссылки: для текста ошибки «наружу»
    while (names.isNotEmpty()) {
        val name = names.removeFirst()
        when (name.toString()) {
            "", "." -> continue
            ".." -> {
                val parent = current.parent
                current = when {
                    parent != null -> parent
                    // Выше корня по строке ссылки — наружу; в самом пути — корень, как в Linux
                    lastTarget != null -> throw ArchiveSymbolicLinkOutsideException(path.toString(), lastTarget)
                    else -> root
                }
                continue
            }
        }
        val next = current.resolve(name)
        val entry = getEntry(next) ?: throw NoSuchFileException(path.toString())
        if (entry.isSymbolicLink && (followLinks || names.isNotEmpty())) {
            if (++followCount > MAX_SYMBOLIC_LINK_FOLLOWS) throw FileSystemLoopException(path.toString())
            val target = entry.symbolicLinkTarget.orEmpty()
            if (target.isEmpty()) throw NoSuchFileException(path.toString())
            if (target.startsWith('/')) throw ArchiveSymbolicLinkOutsideException(path.toString(), target)
            lastTarget = target
            val targetPath = current.fileSystem.getPath(target)
            for (i in targetPath.nameCount - 1 downTo 0) {
                names.addFirst(targetPath.getName(i))
            }
            continue // от папки ссылки, current не меняется
        }
        if (names.isNotEmpty() && !entry.isDirectory) throw NotDirectoryException(path.toString())
        current = next
    }
    return current
}
