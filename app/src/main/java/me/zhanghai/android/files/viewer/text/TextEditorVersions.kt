/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import me.zhanghai.android.files.filejob.WriteFileResult

// Какой текст в поле, какой пишется и какой уже в файле — номерами версий: сравнивать сам текст, до 1 МБ, на каждый
// символ долго. Набранное во время записи остаётся несохранённым
internal class TextEditorVersions {
    private var current = 0
    private var inFile = 0
    private var writing: Int? = null
    private var queued: Int? = null // запишется следом за writing

    var isFileMaybeBroken = false // запись поверх оборвалась: в файле может быть только часть
        private set

    val isWriting: Boolean
        get() = writing != null

    val isChanged: Boolean
        get() = current != inFile || isFileMaybeBroken

    // Есть то, что не в файле и не запишется само
    val hasUnsaved: Boolean
        get() = if (isWriting) current != (queued ?: writing) else isChanged

    fun onEdited() {
        ++current
    }

    // В поле — то, что прочитано из файла
    fun onLoaded() {
        inFile = current
        isFileMaybeBroken = false
    }

    // true — писать сейчас, false — когда кончится текущая запись
    fun onSave(): Boolean {
        if (isWriting) {
            queued = current
            return false
        }
        writing = current
        return true
    }

    // true — теперь пишется отложенное. Запись не удалась — отложенное не пишется: дальше решает человек
    fun onWritten(result: WriteFileResult): Boolean {
        val written = checkNotNull(writing)
        val next = queued
        writing = null
        queued = null

        when (result) {
            WriteFileResult.WRITTEN -> {
                inFile = written
                isFileMaybeBroken = false
            }
            WriteFileResult.UNCHANGED -> {}
            WriteFileResult.MAYBE_BROKEN -> isFileMaybeBroken = true
        }

        if (result != WriteFileResult.WRITTEN || next == null) return false
        writing = next
        return true
    }
}
