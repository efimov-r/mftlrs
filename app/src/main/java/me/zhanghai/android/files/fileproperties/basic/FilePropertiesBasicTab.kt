/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.basic

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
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
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.contentPath
import me.zhanghai.android.files.file.fileSize
import me.zhanghai.android.files.file.formatLong
import me.zhanghai.android.files.file.getMimeTypeName
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.resolveSymbolicLinkTarget
import me.zhanghai.android.files.file.supportsSymbolicLinks
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.fileproperties.FilePropertiesFileViewModel
import me.zhanghai.android.files.fileproperties.FilePropertiesTab
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.provider.archive.ArchiveFileAttributes
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.ui.compose.MftlrsInputDialog
import me.zhanghai.android.files.ui.compose.MftlrsOutlinedButton
import me.zhanghai.android.files.ui.theme.MFTLRS_BUTTON_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import java.io.IOException

// Вкладка «Основное», была FilePropertiesBasicTabFragment. У папки — число файлов и размер,
// обновляются по ходу обхода. У рабочей ссылки размер, содержимое и дата — цели, с подписью об этом
@Composable
internal fun FilePropertiesBasicTab(
    viewModel: FilePropertiesFileViewModel,
    onNavigateToSymbolicLinkTarget: ((FileItem) -> Unit)?,
) {
    val stateful by viewModel.fileLiveData.observeAsState()
    val context = LocalContext.current
    var isEditingTarget by rememberSaveable { mutableStateOf(false) }

    FilePropertiesTab(stateful) { file ->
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
        FilePropertyItem(stringResource(R.string.file_properties_basic_type), typeText(file), copyText = file.mimeType.value)
        file.symbolicLinkTarget?.let { target ->
            SymbolicLinkTargetItem(
                file = file,
                target = target,
                onNavigate = onNavigateToSymbolicLinkTarget,
                onEdit = { isEditingTarget = true },
            )
            if (isEditingTarget) {
                ChangeSymbolicLinkTargetDialog(
                    target = target,
                    onConfirm = { viewModel.changeSymbolicLinkTarget(path, it) },
                    onDismissRequest = { isEditingTarget = false },
                )
            }
        }
        val isWorkingLink = file.attributesNoFollowLinks.isSymbolicLink && !file.isSymbolicLinkBroken
        if (file.attributes.isDirectory) {
            val contents by produceState(DirectoryContents(0, 0), file) {
                directoryContents(file.contentPath).collect { value = it } // у ссылки — папка цели, а не сама ссылка
            }
            FilePropertyItem(
                stringResource(
                    if (isWorkingLink) R.string.file_properties_basic_target_contents else R.string.file_properties_basic_contents
                ),
                directoryContentsText(contents),
            )
        } else if (!file.isBrokenSymbolicLink) { // у битой размер — длина строки цели, не нужен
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

// Цель ссылки полным путём; у относительной — под полем строка как записана. Под ним «Перейти» (рабочая ссылка) и
// «Изменить цель» (где ссылки можно создавать) — кнопками: тап по полю в «Свойствах» значит «изменить»
@Composable
private fun SymbolicLinkTargetItem(
    file: FileItem,
    target: String,
    onNavigate: ((FileItem) -> Unit)?,
    onEdit: () -> Unit,
) {
    val path = file.path
    val resolvedTarget = path.resolveSymbolicLinkTarget(target).toUserFriendlyString()
    FilePropertyItem(
        label = stringResource(R.string.file_properties_basic_symbolic_link_target),
        text = resolvedTarget,
        copyText = resolvedTarget,
        supportingText = if (target.startsWith('/')) {
            null
        } else {
            stringResource(R.string.file_properties_basic_symbolic_link_target_written_format, target)
        },
    )
    val canNavigate = onNavigate != null && !file.isBrokenSymbolicLink
    val canEdit = path.supportsSymbolicLinks && !path.fileSystem.isReadOnly
    if (!canNavigate && !canEdit) return
    // FlowRow: на длинном языке кнопки уходят на вторую строку, а не переносят текст по буквам (compose.md)
    FlowRow(
        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP),
        verticalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP),
    ) {
        if (canNavigate) {
            MftlrsOutlinedButton(onClick = { onNavigate?.invoke(file) }) {
                Text(stringResource(R.string.file_properties_basic_go_to_symbolic_link_target))
            }
        }
        if (canEdit) {
            MftlrsOutlinedButton(onClick = onEdit) {
                Text(stringResource(R.string.file_properties_basic_change_symbolic_link_target))
            }
        }
    }
}

// Новая цель — строка как есть; пустая или прежняя — ОК неактивна
@Composable
private fun ChangeSymbolicLinkTargetDialog(
    target: String,
    onConfirm: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val state = rememberTextFieldState(target, TextRange(0, target.length))
    val newTarget = state.text.toString()
    MftlrsInputDialog(
        title = stringResource(R.string.file_properties_basic_change_symbolic_link_target),
        state = state,
        onConfirm = {
            onDismissRequest()
            onConfirm(newTarget)
            null
        },
        onDismissRequest = onDismissRequest,
        isConfirmEnabled = newTarget.isNotEmpty() && newTarget != target,
    )
}

@Composable
private fun typeText(file: FileItem): String {
    val formatRes = if (file.attributesNoFollowLinks.isSymbolicLink && !file.isSymbolicLinkBroken) {
        R.string.file_properties_basic_type_symbolic_link_format
    } else {
        R.string.file_properties_basic_type_format
    }
    return stringResource(formatRes, file.getMimeTypeName(LocalContext.current), file.mimeType.value)
}

@Composable
private fun directoryContentsText(contents: DirectoryContents): String {
    if (contents.count == 0) return stringResource(R.string.empty)
    val context = LocalContext.current
    val size = contents.size.asFileSize()
    val sizeText = if (size.isHumanReadableInBytes) size.formatInBytes(context) else size.formatHumanReadable(context)
    return pluralStringResource(R.plurals.file_properties_basic_contents_format, contents.count, contents.count, sizeText)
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

private data class DirectoryContents(val count: Int, val size: Long)

// Обход папки в фоне; промежуточный итог — не чаще раза в 200 мс, в конце — окончательный
private fun directoryContents(directory: Path): Flow<DirectoryContents> =
    channelFlow {
        var count = 0
        var size = 0L
        var lastTimeMillis = System.currentTimeMillis()
        Files.walkFileTree(directory, object : FileVisitor<Path> {
            override fun preVisitDirectory(directory: Path, attributes: BasicFileAttributes): FileVisitResult =
                visit(directory, attributes, null)

            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult =
                visit(file, attributes, null)

            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult =
                visit(file, null, exception)

            override fun postVisitDirectory(directory: Path, exception: IOException?): FileVisitResult =
                visit(null, null, exception)

            private fun visit(path: Path?, attributes: BasicFileAttributes?, exception: IOException?): FileVisitResult {
                if (!isActive) return FileVisitResult.TERMINATE
                if (path == directory) return FileVisitResult.CONTINUE
                path?.let { ++count }
                attributes?.let { size += it.size() }
                exception?.printStackTrace()
                val currentTimeMillis = System.currentTimeMillis()
                if (currentTimeMillis >= lastTimeMillis + INTERVAL_MILLIS) {
                    trySend(DirectoryContents(count, size))
                    lastTimeMillis = currentTimeMillis
                }
                return FileVisitResult.CONTINUE
            }
        })
        send(DirectoryContents(count, size))
    }
        .buffer(Channel.CONFLATED)
        .catch { it.printStackTrace() }
        .flowOn(Dispatchers.IO)

private const val INTERVAL_MILLIS = 200L
