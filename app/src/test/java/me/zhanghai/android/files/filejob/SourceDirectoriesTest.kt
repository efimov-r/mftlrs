/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceDirectoriesTest {
    private val directories = SourceDirectories()
    private val deleted = mutableListOf<String>()
    private var excludedCount = 0

    @Test
    fun nothingSkipped_allDeleted() {
        directory("a") {
            file("a/1")
            directory("a/b") { file("a/b/2") }
        }

        assertEquals(listOf("a/1", "a/b/2", "a/b", "a"), deleted)
        assertEquals(0, excludedCount)
    }

    @Test
    fun skippedFile_keepsDirectoriesAboveOnly() {
        directory("a") {
            directory("a/b") {
                file("a/b/1", isSkipped = true)
                file("a/b/2")
            }
            directory("a/c") { file("a/c/3") }
        }

        assertEquals(listOf("a/b/2", "a/c/3", "a/c"), deleted)
        assertEquals(2, excludedCount)
    }

    @Test
    fun skippedDirectory_keepsItsParent() {
        directory("a") {
            directory("a/b", isSkipped = true) {}
            directory("a/c") {}
        }

        assertEquals(listOf("a/c"), deleted)
        assertEquals(1, excludedCount)
    }

    // Пропущен сам выделенный файл: папок нет, следующий выделенный — как обычно
    @Test
    fun skippedFileWithoutDirectory() {
        file("1", isSkipped = true)
        directory("a") { file("a/2") }

        assertEquals(listOf("a/2", "a"), deleted)
        assertEquals(0, excludedCount)
    }

    // Оставленная папка вычитается из счёта один раз, сколько бы в ней ни пропустили
    @Test
    fun keep_countsEachDirectoryOnce() {
        directories.enter()
        directories.enter()
        assertEquals(2, directories.removableCount)
        assertEquals(2, directories.keep())
        assertEquals(0, directories.removableCount)
        assertEquals(0, directories.keep())

        directories.leave()
        directories.enter()
        assertEquals(1, directories.removableCount)
        assertEquals(1, directories.keep())
    }

    // Как операция: ошибка и «Пропустить» — вместо удаления
    private fun file(name: String, isSkipped: Boolean = false) {
        if (isSkipped) excludedCount += directories.keep() else deleted += name
    }

    private fun directory(name: String, isSkipped: Boolean = false, content: () -> Unit) {
        directories.enter()
        content()
        if (!directories.leave()) file(name, isSkipped)
    }
}
