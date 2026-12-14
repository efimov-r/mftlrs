/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import androidx.annotation.WorkerThread
import java8.nio.file.FileSystemException
import java8.nio.file.InvalidPathException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import me.zhanghai.android.files.filejob.getPathForDuplicate
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.createSymbolicLink
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.common.isDirectory
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.sftp.isSftpPath
import me.zhanghai.android.files.provider.smb.isSmbPath

private val log = Logger("Files")

// Умеет ли хранилище создавать ссылки — по типу, без догадок о папках: локальная ФС, SFTP, SMB. Архив, SAF, content,
// FTP, WebDAV не умеют вовсе. Конкретная папка всё равно может отказать (папка пользователя, SD-карта — FUSE,
// vfat/exFAT, сервер) — это видно только при создании, текст ошибки — «возможно, нельзя»
val Path.supportsSymbolicLinks: Boolean
    get() = isLinuxPath || isSftpPath || isSmbPath

// Строка цели новой ссылки в этой папке, относительная: «../a/target.txt»
fun Path.relativizeSymbolicLinkTarget(target: Path): String = relativize(target).toString().ifEmpty { "." }

// Не созданная ссылка: на что и почему (текст причины без имени класса, если есть)
class SymbolicLinkFailure(val target: Path, val name: String, val reason: String)

// Ссылки на targets в directory, по очереди; ошибка одной не мешает остальным. Имя — name (только при одной цели)
// или имя цели, занято — с номером, как при копировании. Цель — абсолютным путём или относительным от directory.
// Возвращает несозданные. Вызывать не на главном потоке
@WorkerThread
fun createSymbolicLinks(targets: List<Path>, directory: Path, name: String?, isRelative: Boolean): List<SymbolicLinkFailure> =
    targets.mapNotNull { target ->
        val linkName = name ?: target.fileName.toString()
        try {
            var link = directory.resolve(linkName)
            if (link.exists(LinkOption.NOFOLLOW_LINKS)) {
                link = getPathForDuplicate(link, target.isDirectory())
            }
            val targetString = if (isRelative) directory.relativizeSymbolicLinkTarget(target) else target.toString()
            link.createSymbolicLink(targetString.toByteString())
            null
        } catch (e: Exception) { // не только IOException: провайдеры бросают и UnsupportedOperationException
            log.w(e) {
                "Ссылка $linkName в ${directory.toLogString()} на ${target.toLogString()} не создана"
            }
            val reason = (e as? FileSystemException)?.reason ?: e.message ?: e.javaClass.simpleName
            SymbolicLinkFailure(target, linkName, reason)
        }
    }

// Цель новой ссылки в этой папке из поля ввода: абсолютный путь — как есть, относительный — от папки; пусто или
// недопустимый путь — null. Существовать цель не обязана: будет битая ссылка
fun Path.parseSymbolicLinkTargetInput(text: String): Path? {
    if (text.isBlank()) return null
    return try {
        resolve(text).normalize()
    } catch (e: InvalidPathException) {
        null
    }
}

// Полный путь цели ссылки: относительная строка — от папки ссылки, абсолютная — как есть
fun Path.resolveSymbolicLinkTarget(target: String): Path {
    val parent = parent ?: return fileSystem.getPath(target).normalize()
    return parent.resolve(target).normalize()
}

// Битая: цели нет, она вне архива или ссылки идут по кругу. Нет доступа к цели — не битая: цель есть
val FileItem.isBrokenSymbolicLink: Boolean
    get() = symbolicLinkTargetProblem.let { it != null && it != SymbolicLinkTargetProblem.ACCESS_DENIED }

// Цель есть, но прочитать её нельзя: «Перейти к цели» есть, открыть и отправить — нечего
val FileItem.isSymbolicLinkTargetAccessDenied: Boolean
    get() = symbolicLinkTargetProblem == SymbolicLinkTargetProblem.ACCESS_DENIED

// Цель не прочитана, битая или без доступа: нечего открыть, отправить, выбрать для другого приложения
val FileItem.isSymbolicLinkTargetUnreadable: Boolean
    get() = symbolicLinkTargetProblem != null

// Путь цели у ссылки, по которой можно перейти (рабочая или без доступа), null — не ссылка или битая
val FileItem.symbolicLinkTargetPath: Path?
    get() {
        val target = symbolicLinkTarget ?: return null
        if (isBrokenSymbolicLink) return null
        return path.resolveSymbolicLinkTarget(target)
    }

// Цель для показа: вне архива — строка как записана (путь в архиве ввёл бы в заблуждение); в архиве — путь архива и
// путь внутри него, как в крошках («…/a.tar/dir/x»), а не URI archive://; иначе — полный путь
fun FileItem.symbolicLinkTargetDisplayPath(target: String): String {
    if (symbolicLinkTargetProblem == SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE) return target
    val targetPath = path.resolveSymbolicLinkTarget(target)
    if (targetPath.isArchivePath) {
        return targetPath.archiveFile.toUserFriendlyString().trimEnd('/') + targetPath.toString()
    }
    return targetPath.toUserFriendlyString()
}

// Путь, откуда читать содержимое: у рабочей ссылки — цель
val FileItem.contentPath: Path
    get() = symbolicLinkTargetPath ?: path