/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.settings

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.compat.reversedCompat
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.symbolicLinkTargetPath

@Parcelize
data class FileSortOptions(
    val by: By,
    val order: Order,
    val isDirectoriesFirst: Boolean
) : Parcelable {
    // Indices of the files that pass the filter, in the sorted order.
    fun sortedIndices(files: List<FileItem>, filter: (FileItem) -> Boolean): List<Int> =
        files.indices.filter { filter(files[it]) }
            .map { SortItem(it, files[it]) }
            .sortedWith(createComparator())
            .map { it.index }

    // Whether a file that was read again has the same place among the same files.
    fun isSamePlace(file: FileItem, newFile: FileItem): Boolean =
        file === newFile || file.path == newFile.path
            && file.isHidden == newFile.isHidden
            && file.attributes.isDirectory == newFile.attributes.isDirectory
            // The key depends on the language too.
            && file.nameCollationKey.compareTo(newFile.nameCollationKey) == 0
            && when (by) {
                By.NAME -> true
                By.TYPE -> file.symbolicLinkTargetPath == newFile.symbolicLinkTargetPath
                By.SIZE -> file.attributes.size() == newFile.attributes.size()
                By.LAST_MODIFIED ->
                    file.attributes.lastModifiedTime() == newFile.attributes.lastModifiedTime()
            }

    // The name is decoded from the path every time, so it's taken once per file and not in every
    // comparison, where it was most of the sorting time.
    private inner class SortItem(val index: Int, val file: FileItem) {
        val isNameUnimportant = file.name.let { name ->
            NAME_UNIMPORTANT_PREFIXES.any { name.startsWith(it) }
        }
        val extension = if (by == By.TYPE) file.extension else ""
    }

    private fun createComparator(): Comparator<SortItem> {
        var comparator = compareBy<SortItem> { it.isNameUnimportant }
            .thenBy { it.file.nameCollationKey }
        when (by) {
            // Nothing to do.
            By.NAME -> {}
            By.TYPE ->
                comparator = compareBy<SortItem, String>(String.CASE_INSENSITIVE_ORDER) {
                    it.extension
                }.then(comparator)
            By.SIZE ->
                comparator = compareBy<SortItem> { it.file.attributes.size() }.then(comparator)
            By.LAST_MODIFIED ->
                comparator = compareBy<SortItem> { it.file.attributes.lastModifiedTime() }
                    .then(comparator)
        }
        when (order) {
            Order.ASCENDING -> {}
            Order.DESCENDING -> comparator = comparator.reversedCompat()
        }
        if (isDirectoriesFirst) {
            val isDirectoryComparator = compareBy<SortItem> { it.file.attributes.isDirectory }
                .reversedCompat()
            comparator = isDirectoryComparator.then(comparator)
        }
        return comparator
    }

    companion object {
        // Same behavior as Nautilus.
        private val NAME_UNIMPORTANT_PREFIXES = listOf(".", "#")
    }

    enum class By {
        NAME,
        TYPE,
        SIZE,
        LAST_MODIFIED
    }

    enum class Order {
        ASCENDING,
        DESCENDING
    }
}
