/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.basic

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import java8.nio.file.FileVisitResult
import java8.nio.file.FileVisitor
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.contentPath
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.file.fileSize
import me.zhanghai.android.files.file.formatLong
import me.zhanghai.android.files.file.getMimeTypeName
import me.zhanghai.android.files.file.getName
import me.zhanghai.android.files.file.SymbolicLinkTargetProblem
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.isSymbolicLinkTargetUnreadable
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.supportsSymbolicLinks
import me.zhanghai.android.files.file.symbolicLinkTargetDisplayPath
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.fileproperties.FilePropertyAction
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.ArchiveFileAttributes
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.ui.compose.MftlrsNavigationRow
import me.zhanghai.android.files.ui.page.MftlrsPage
import java.io.IOException

private val log = Logger("Properties")

// Общие поля «Свойств» над разделами (была вкладка «Основное», FilePropertiesBasicTabFragment). У папки — число
// папок и файлов и размер, обновляются по ходу обхода. У рабочей ссылки тип, размер, содержимое и дата — цели, с подписью об
// этом. Тип — по расширению; если первые байты говорят другое — по содержимому, с пометкой
@Composable
internal fun FilePropertiesBasicItems(
    file: FileItem,
    openPage: (MftlrsPage) -> Unit,
    onNavigateToSymbolicLinkTarget: ((FileItem) -> Unit)?,
) {
    val context = LocalContext.current

    Column {
        FilePropertyItem(stringResource(R.string.file_properties_basic_name), file.name, copyText = file.name)
        val path = file.path
        if (path.isArchivePath) {
            val archiveFile = path.archiveFile.toUserFriendlyString()
            FilePropertyItem(stringResource(R.string.file_properties_basic_archive_file), archiveFile, copyText = archiveFile)
            val entryName = (file.attributes as ArchiveFileAttributes).entryName()
            FilePropertyItem(stringResource(R.string.file_properties_basic_archive_entry), entryName, copyText = entryName)
        } else {
            path.parent?.toString()?.let {
                FilePropertyItem(stringResource(R.string.file_properties_basic_parent_directory), it, copyText = it)
            }
        }
        if (!file.attributesNoFollowLinks.isDirectory) { // папку видно по «Содержимое»; у ссылки на папку тип нужен
            TypeItem(file)
        }
        file.symbolicLinkTarget?.let { target ->
            SymbolicLinkTargetItem(
                file = file,
                target = target,
                onNavigate = onNavigateToSymbolicLinkTarget,
                onEdit = { openPage(ChangeSymbolicLinkTargetPage(file)) },
            )
        }
        val isWorkingLink = file.attributesNoFollowLinks.isSymbolicLink && !file.isSymbolicLinkBroken
        if (file.attributes.isDirectory) {
            val contents by produceState(DirectoryContents(0, 0, 0), file) {
                directoryContents(file.contentPath).collect { value = it } // у ссылки — папка цели, а не сама ссылка
            }
            FilePropertyItem(
                stringResource(
                    if (isWorkingLink) R.string.file_properties_basic_target_contents else R.string.file_properties_basic_contents
                ),
                directoryContentsText(contents),
            )
        } else if (!file.isSymbolicLinkTargetUnreadable) { // у битой и без доступа размер — длина строки цели, не нужен
            FilePropertyItem(
                stringResource(if (isWorkingLink) R.string.file_properties_basic_target_size else R.string.file_properties_basic_size),
                sizeText(file, context),
            )
        }
        FilePropertyItem(
            stringResource(
                if (isWorkingLink) {
                    R.string.file_properties_basic_target_last_modification_time
                } else {
                    R.string.file_properties_basic_last_modification_time
                }
            ),
            file.attributes.lastModifiedTime().toInstant().formatLong(),
        )
    }
}

// Тип по расширению; первые байты файла говорят другое — тип по содержимому, под ним «Определён по содержимому,
// расширение .jpg». Байты читаются в фоне у обычного непустого файла вне архива (в архиве чтение записи — распаковка)
@Composable
private fun TypeItem(file: FileItem) {
    val canDetect = file.attributes.isRegularFile && file.attributes.size() > 0 && !file.path.isArchivePath
    val detected by produceState<ContentType?>(null, file) {
        if (!canDetect) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                file.contentPath.newInputStream().use { detectContentType(it.readUpTo(CONTENT_TYPE_HEADER_SIZE)) }
            } catch (e: Exception) {
                log.d(e) { "Не прочитано начало ${file.path.toLogString()}" }
                null
            }
        }?.takeIf { isContentTypeMismatch(it, file.mimeType.value) }
    }

    val detectedType = detected
    if (detectedType == null) {
        FilePropertyItem(stringResource(typeLabelRes(file)), typeText(file), copyText = file.mimeType.value)
        return
    }
    val context = LocalContext.current
    val extension = file.extension
    FilePropertyItem(
        label = stringResource(typeLabelRes(file)),
        text = stringResource(
            R.string.file_properties_basic_type_format,
            MimeType(detectedType.mimeType).getName(detectedType.extension, context),
            detectedType.mimeType,
        ),
        copyText = detectedType.mimeType,
        supportingText = if (extension.isEmpty()) {
            stringResource(R.string.file_properties_basic_type_by_contents_no_extension)
        } else {
            stringResource(R.string.file_properties_basic_type_by_contents_extension_format, extension)
        },
    )
}

private fun java.io.InputStream.readUpTo(size: Int): ByteArray {
    val buffer = ByteArray(size)
    var total = 0
    while (total < size) {
        val count = read(buffer, total, size - total)
        if (count == -1) break
        total += count
    }
    return buffer.copyOf(total)
}

// Цель ссылки полным путём; у относительной — под ним строка как записана. Справа «Перейти» (рабочая ссылка) и
// копирование; ниже строка-переход «Изменить цель» (где ссылки можно создавать)
@Composable
private fun SymbolicLinkTargetItem(
    file: FileItem,
    target: String,
    onNavigate: ((FileItem) -> Unit)?,
    onEdit: () -> Unit,
) {
    val path = file.path
    val resolvedTarget = file.symbolicLinkTargetDisplayPath(target) // вне архива — строка как записана
    val canNavigate = onNavigate != null && !file.isBrokenSymbolicLink // без доступа — переход есть
    val isOutsideArchive = file.symbolicLinkTargetProblem == SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE
    FilePropertyItem(
        label = stringResource(R.string.file_properties_basic_symbolic_link_target),
        text = resolvedTarget,
        copyText = resolvedTarget,
        supportingText = if (target.startsWith('/') || isOutsideArchive) {
            null
        } else {
            stringResource(R.string.file_properties_basic_symbolic_link_target_written_format, target)
        },
        action = if (canNavigate) {
            FilePropertyAction(
                R.drawable.folder_open_icon_control_normal_24dp,
                stringResource(R.string.file_properties_basic_go_to_symbolic_link_target),
            ) { onNavigate?.invoke(file) }
        } else {
            null
        },
    )
    if (path.supportsSymbolicLinks && !path.fileSystem.isReadOnly) {
        MftlrsNavigationRow(stringResource(R.string.file_properties_basic_change_symbolic_link_target), onClick = onEdit)
    }
}

@Composable
private fun typeText(file: FileItem): String =
    stringResource(R.string.file_properties_basic_type_format, file.getMimeTypeName(LocalContext.current), file.mimeType.value)

// У рабочей ссылки — «Тип цели», как «Размер цели»: «Ссылка на %s» не склоняет имя типа («Ссылка на Папка»)
private fun typeLabelRes(file: FileItem): Int =
    if (file.attributesNoFollowLinks.isSymbolicLink && !file.isSymbolicLinkBroken) {
        R.string.file_properties_basic_target_type
    } else {
        R.string.file_properties_basic_type
    }

// «3 папки, 12 файлов, 4,5 МБ»; пустая — «Пусто»
@Composable
private fun directoryContentsText(contents: DirectoryContents): String {
    if (contents.directoryCount == 0 && contents.fileCount == 0) return stringResource(R.string.empty)
    val context = LocalContext.current
    val size = contents.size.asFileSize()
    val parts = buildList {
        if (contents.directoryCount > 0) {
            add(
                pluralStringResource(
                    R.plurals.file_list_subtitle_directory_count_format,
                    contents.directoryCount,
                    contents.directoryCount,
                )
            )
        }
        if (contents.fileCount > 0) {
            add(pluralStringResource(R.plurals.file_list_subtitle_file_count_format, contents.fileCount, contents.fileCount))
        }
        add(if (size.isHumanReadableInBytes) size.formatInBytes(context) else size.formatHumanReadable(context))
    }
    return parts.joinToString(stringResource(R.string.file_list_subtitle_separator))
}

@Composable
private fun sizeText(file: FileItem, context: Context): String {
    val size = file.attributes.fileSize
    val sizeInBytes = size.formatInBytes(context)
    if (size.isHumanReadableInBytes) return sizeInBytes
    return stringResource(
        R.string.file_properties_basic_size_with_human_readable_format,
        size.formatHumanReadable(context),
        sizeInBytes,
    )
}

private data class DirectoryContents(val directoryCount: Int, val fileCount: Int, val size: Long)

// Обход папки в фоне; промежуточный итог — не чаще раза в 200 мс, в конце — окончательный. Папкой считается то, что
// обход открывает как папку, остальное (и то, что не прочиталось) — файлом
private fun directoryContents(directory: Path): Flow<DirectoryContents> =
    channelFlow {
        var directoryCount = 0
        var fileCount = 0
        var size = 0L
        var lastTimeMillis = System.currentTimeMillis()
        Files.walkFileTree(directory, object : FileVisitor<Path> {
            override fun preVisitDirectory(directory: Path, attributes: BasicFileAttributes): FileVisitResult =
                visit(directory, attributes, null, isDirectory = true)

            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult =
                visit(file, attributes, null, isDirectory = attributes.isDirectory)

            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult =
                visit(file, null, exception, isDirectory = false)

            override fun postVisitDirectory(directory: Path, exception: IOException?): FileVisitResult =
                visit(null, null, exception, isDirectory = false)

            private fun visit(
                path: Path?,
                attributes: BasicFileAttributes?,
                exception: IOException?,
                isDirectory: Boolean,
            ): FileVisitResult {
                if (!isActive) return FileVisitResult.TERMINATE
                if (path == directory) return FileVisitResult.CONTINUE
                if (path != null) {
                    if (isDirectory) ++directoryCount else ++fileCount
                }
                attributes?.let { size += it.size() }
                exception?.let { log.d(it) { "Размер папки: не прочитан ${path.toLogString()}" } }
                val currentTimeMillis = System.currentTimeMillis()
                if (currentTimeMillis >= lastTimeMillis + INTERVAL_MILLIS) {
                    trySend(DirectoryContents(directoryCount, fileCount, size))
                    lastTimeMillis = currentTimeMillis
                }
                return FileVisitResult.CONTINUE
            }
        })
        send(DirectoryContents(directoryCount, fileCount, size))
    }
        .buffer(Channel.CONFLATED)
        .catch { log.d(it) { "Размер папки ${directory.toLogString()}: обход прерван" } }
        .flowOn(Dispatchers.IO)

private const val INTERVAL_MILLIS = 200L
