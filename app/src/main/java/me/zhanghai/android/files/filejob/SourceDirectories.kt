/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

// Обход папок при переносе и удалении. Пропущено что-то внутри — папка остаётся, и все папки над ней тоже
internal class SourceDirectories {
    private val isKept = ArrayDeque<Boolean>() // папки, внутри которых сейчас обход: от источника до текущей

    // Сколько из них после обхода удалится
    val removableCount: Int
        get() = isKept.count { !it }

    fun enter() {
        isKept.addLast(false)
    }

    // Пропущено что-то в текущей папке. Возвращает, сколько папок остаётся из-за этого — без оставленных раньше
    fun keep(): Int {
        val count = removableCount
        isKept.indices.forEach { isKept[it] = true }
        return count
    }

    // true — папка остаётся
    fun leave(): Boolean = isKept.removeLast()
}
