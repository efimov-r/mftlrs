/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.directory
import me.zhanghai.android.files.filelist.file
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.settings.FileSortOptions
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class FolderSorterTest {
    private val dir = linuxPath("/d")
    private val byName = FileSortOptions(By.NAME, Order.ASCENDING, true)
    private val bySize = FileSortOptions(By.SIZE, Order.ASCENDING, true)
    private val byDate = FileSortOptions(By.LAST_MODIFIED, Order.ASCENDING, true)
    private val sorter = FolderSorter()

    private fun sort(files: List<FileItem>, options: FileSortOptions = byName, showHidden: Boolean = true) =
        sorter.sort(dir, files, showHidden, options)

    private fun List<FileItem>.names() = map { it.name }

    @Test
    fun hidesHiddenAndSorts() {
        val files = listOf(file("/d/b"), file("/d/.h", isHidden = true), directory("/d/z"), file("/d/a"))

        assertEquals(listOf("z", "a", "b"), sort(files, showHidden = false).names())
        assertEquals(listOf("z", "a", "b", ".h"), sort(files, showHidden = true).names())
    }

    @Test
    fun sameList_sameResult() {
        val files = listOf(file("/d/b"), file("/d/a"))

        assertSame(sort(files), sort(files))
    }

    @Test
    fun otherOptions_sortedAgain() {
        val files = listOf(file("/d/b", size = 1), file("/d/a", size = 2))

        assertEquals(listOf("a", "b"), sort(files).names())
        assertEquals(listOf("b", "a"), sort(files, bySize).names())
        assertEquals(listOf("a", "b"), sort(files).names())
    }

    // Папку перечитали, порядок тот же: на экране — свежие файлы, а не прежние
    @Test
    fun readAgain_newFilesInPlaces() {
        sort(listOf(file("/d/b", size = 1), file("/d/.h", isHidden = true), file("/d/a")), showHidden = false)
        val files = listOf(file("/d/b", size = 5), file("/d/.h", isHidden = true), file("/d/a"))

        val sorted = sort(files, showHidden = false)

        assertSame(files[2], sorted[0])
        assertSame(files[0], sorted[1])
        assertEquals(2, sorted.size)
    }

    @Test
    fun readAgain_changedKey_sortedAgain() {
        sort(listOf(file("/d/b", size = 1), file("/d/a", size = 2)), bySize)
        assertEquals(listOf("a", "b"), sort(listOf(file("/d/b", size = 3), file("/d/a", size = 2)), bySize).names())

        sort(listOf(file("/d/b", lastModified = 1000), file("/d/a", lastModified = 2000)), byDate)
        val touched = listOf(file("/d/b", lastModified = 3000), file("/d/a", lastModified = 2000))
        assertEquals(listOf("a", "b"), sort(touched, byDate).names())
    }

    @Test
    fun readAgain_changedFiles_sortedAgain() {
        sort(listOf(file("/d/b"), file("/d/c")))

        assertEquals(listOf("a", "b", "c"), sort(listOf(file("/d/b"), file("/d/c"), file("/d/a"))).names()) // новый
        assertEquals(listOf("b", "c", "d"), sort(listOf(file("/d/b"), file("/d/c"), file("/d/d"))).names()) // имя
        assertEquals(listOf("d", "b"), sort(listOf(file("/d/b"), directory("/d/d"))).names()) // удалён, стал папкой
        assertEquals(listOf("b"), sort(listOf(file("/d/b"), file("/d/d", isHidden = true)), showHidden = false).names())
    }

    // Соседи свайпа: порядок трёх последних папок помним
    @Test
    fun threeFoldersRemembered() {
        val files = listOf(file("/d/b"), file("/d/a"))
        val folders = listOf("/1", "/2", "/3", "/4").map { linuxPath(it) }
        val first = sorter.sort(folders[0], files, true, byName)
        sorter.sort(folders[1], files, true, byName)
        sorter.sort(folders[2], files, true, byName)

        assertSame(first, sorter.sort(folders[0], files, true, byName))

        sorter.sort(folders[1], files, true, byName)
        sorter.sort(folders[2], files, true, byName)
        sorter.sort(folders[3], files, true, byName) // вытеснила самую давнюю — первую
        assertNotSame(first, sorter.sort(folders[0], files, true, byName))
    }
}
