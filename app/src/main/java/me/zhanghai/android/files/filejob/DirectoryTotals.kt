/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

// Сколько файлов и байт в каждой папке вместе с ней самой. Запоминается при подсчёте перед копированием и переносом:
// пропущенная папка уходит из счёта операции со всем содержимым, а читать её второй раз не надо (на сервере это долго)
internal class DirectoryTotals<K> {
    class Total(val fileCount: Int, val size: Long)

    private val totals = mutableMapOf<K, Total>()

    // Общий счёт перед входом в каждую из открытых сейчас папок
    private val totalsBefore = ArrayDeque<Total>()

    operator fun get(directory: K): Total? = totals[directory]

    // fileCount и size — общий счёт, в котором самой папки ещё нет
    fun enter(fileCount: Int, size: Long) {
        totalsBefore.addLast(Total(fileCount, size))
    }

    fun leave(directory: K, fileCount: Int, size: Long) {
        val before = totalsBefore.removeLast()
        totals[directory] = Total(fileCount - before.fileCount, size - before.size)
    }

    // Подсчёт оборвался посреди папок: вошли, но уже не выйдем
    fun leaveAll() = totalsBefore.clear()
}
