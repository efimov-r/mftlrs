/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.file

import android.os.Parcelable
import androidx.annotation.WorkerThread
import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemLoopException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.ArchiveSymbolicLinkOutsideException
import me.zhanghai.android.files.provider.common.AndroidFileTypeDetector
import me.zhanghai.android.files.provider.common.isHidden
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.readSymbolicLinkByteString
import me.zhanghai.android.files.util.ParcelableParceler
import java.io.IOException
import java.text.CollationKey
import java.text.Collator

private val log = Logger("Files")

// Почему цель ссылки не прочитана
enum class SymbolicLinkTargetProblem {
    NOT_FOUND, // и любая другая ошибка чтения
    OUTSIDE_ARCHIVE, // ссылка в архиве ведёт наружу: абсолютная цель или «..» выше корня архива
    LOOP, // ссылки ведут по кругу
    ACCESS_DENIED, // цель, скорее всего, есть, но прочитать её нельзя — ссылка не битая
}

@Parcelize
data class FileItem(
    val path: @WriteWith<ParcelableParceler> Path,
    val nameCollationKey: @WriteWith<ParcelableParceler> CollationKey,
    val attributesNoFollowLinks: @WriteWith<ParcelableParceler> BasicFileAttributes,
    val symbolicLinkTarget: String?,
    private val symbolicLinkTargetAttributes: @WriteWith<ParcelableParceler> BasicFileAttributes?,
    val isHidden: Boolean,
    val mimeType: MimeType,
    private val symbolicLinkTargetError: SymbolicLinkTargetProblem? = null,
) : Parcelable {
    val attributes: BasicFileAttributes
        get() = symbolicLinkTargetAttributes ?: attributesNoFollowLinks

    // Цель не прочитана — нечего открыть, отправить, показать миниатюрой. Почему — symbolicLinkTargetProblem: при
    // ACCESS_DENIED ссылка не битая (isBrokenSymbolicLink), хотя цели тоже нет
    val isSymbolicLinkBroken: Boolean
        get() {
            check(attributesNoFollowLinks.isSymbolicLink) { "Not a symbolic link" }
            return symbolicLinkTargetAttributes == null
        }

    // null — не ссылка или цель прочитана
    val symbolicLinkTargetProblem: SymbolicLinkTargetProblem?
        get() = if (attributesNoFollowLinks.isSymbolicLink && symbolicLinkTargetAttributes == null) {
            symbolicLinkTargetError ?: SymbolicLinkTargetProblem.NOT_FOUND
        } else {
            null
        }
}

@WorkerThread
@Throws(IOException::class)
fun Path.loadFileItem(): FileItem {
    val nameCollationKey = Collator.getInstance().getCollationKeyForFileName(name)
    val attributes = readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    val isHidden = isHidden
    if (!attributes.isSymbolicLink) {
        val mimeType = AndroidFileTypeDetector.getMimeType(this, attributes).asMimeType()
        return FileItem(this, nameCollationKey, attributes, null, null, isHidden, mimeType)
    }
    val symbolicLinkTarget = readSymbolicLinkByteString().toString()
    var symbolicLinkTargetError: SymbolicLinkTargetProblem? = null
    val symbolicLinkTargetAttributes = try {
        readAttributes(BasicFileAttributes::class.java)
    } catch (e: IOException) {
        log.d(e) { "Цель ссылки не прочитана: ${toLogString()}" }
        symbolicLinkTargetError = e.toSymbolicLinkTargetProblem()
        null
    }
    // Type of a working link is determined by its target, e.g. a link without extension to a text
    // file.
    val mimeType = if (symbolicLinkTargetAttributes != null) {
        AndroidFileTypeDetector.getMimeType(
            resolveSymbolicLinkTarget(symbolicLinkTarget), symbolicLinkTargetAttributes
        )
    } else {
        AndroidFileTypeDetector.getMimeType(this, attributes)
    }.asMimeType()
    return FileItem(
        this, nameCollationKey, attributes, symbolicLinkTarget, symbolicLinkTargetAttributes,
        isHidden, mimeType, symbolicLinkTargetError
    )
}

// Ошибка чтения цели ссылки → причина. Петлю дают Linux (ELOOP), root и SFTP (LINK_LOOP; OpenSSH её не отличает)
internal fun IOException.toSymbolicLinkTargetProblem(): SymbolicLinkTargetProblem =
    when (this) {
        is ArchiveSymbolicLinkOutsideException -> SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE
        is FileSystemLoopException -> SymbolicLinkTargetProblem.LOOP
        is AccessDeniedException -> SymbolicLinkTargetProblem.ACCESS_DENIED
        else -> SymbolicLinkTargetProblem.NOT_FOUND
    }
