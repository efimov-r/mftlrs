/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.settings.FileSortOptions
import kotlin.time.measureTimedValue

private val log = Logger("FileList")

private const val MAX_FOLDERS = 3 // текущая и два соседа свайпа

// Файлы папки для экрана: без скрытых, по порядку. Один список приходит несколько раз за вход — копия из кэша, потом
// чтение, у соседа ещё и свайп, — поэтому порядок последних папок помним. Перечитанные файлы — другие объекты: встают на
// прежние места, если для сортировки ничего не изменилось. Только на главном потоке
internal class FolderSorter {
    private class Entry(
        val files: List<FileItem>,
        val showHiddenFiles: Boolean,
        val sortOptions: FileSortOptions,
        val order: List<Int>,
        val sortedFiles: List<FileItem>,
    )

    private val entries = object : LinkedHashMap<Path, Entry>(MAX_FOLDERS, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Path, Entry>): Boolean = size > MAX_FOLDERS
    }

    fun sort(
        directory: Path,
        files: List<FileItem>,
        showHiddenFiles: Boolean,
        sortOptions: FileSortOptions,
    ): List<FileItem> {
        val entry = entries[directory]
            ?.takeIf { it.showHiddenFiles == showHiddenFiles && it.sortOptions == sortOptions }
        if (entry != null && entry.files === files) return entry.sortedFiles

        val order = if (entry != null && isSameOrder(entry.files, files, sortOptions)) {
            entry.order
        } else {
            val (order, duration) = measureTimedValue {
                sortOptions.sortedIndices(files) { showHiddenFiles || !it.isHidden }
            }
            log.d { "Сортировка ${directory.toLogString()}: ${files.size} шт. за ${duration.inWholeMilliseconds} мс" }
            order
        }
        val sortedFiles = order.map { files[it] }
        entries[directory] = Entry(files, showHiddenFiles, sortOptions, order, sortedFiles)
        return sortedFiles
    }

    private fun isSameOrder(files: List<FileItem>, newFiles: List<FileItem>, sortOptions: FileSortOptions): Boolean =
        files.size == newFiles.size && files.indices.all { sortOptions.isSamePlace(files[it], newFiles[it]) }
}
