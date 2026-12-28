/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectoryTotalsTest {
    private val totals = DirectoryTotals<String>()
    private var fileCount = 0
    private var size = 0L

    @Test
    fun nestedDirectories_countedWithContents() {
        add(100) // файл рядом, до папки
        directory("a") {
            add(10)
            directory("a/b") {
                add(1)
                add(2)
            }
            add(20)
        }
        add(200)

        assertTotal("a", 6, 33) // a, b и четыре файла
        assertTotal("a/b", 3, 3)
    }

    @Test
    fun emptyDirectory_onlyItself() {
        directory("a") {}
        directory("b") {}

        assertTotal("a", 1, 0)
        assertTotal("b", 1, 0)
    }

    @Test
    fun notDirectory_noTotal() {
        directory("a") { add(1) }

        assertNull(totals["a/file"])
    }

    // Архив не дочитался, счёт вернули назад; второй раз прочитался — «Повторить»
    @Test
    fun interruptedCount_startsAnew() {
        add(100)
        totals.enter(fileCount, size)
        add(0)
        totals.enter(fileCount, size)
        add(0)
        add(5)
        totals.leaveAll()
        fileCount = 1
        size = 100

        directory("a") {
            directory("a/b") { add(5) }
            add(7)
        }

        assertTotal("a", 4, 12)
        assertTotal("a/b", 2, 5)
    }

    private fun add(fileSize: Long) {
        ++fileCount
        size += fileSize
    }

    private fun directory(name: String, content: () -> Unit) {
        totals.enter(fileCount, size)
        add(0)
        content()
        totals.leave(name, fileCount, size)
    }

    private fun assertTotal(name: String, fileCount: Int, size: Long) {
        assertEquals(fileCount, totals[name]?.fileCount)
        assertEquals(size, totals[name]?.size)
    }
}
