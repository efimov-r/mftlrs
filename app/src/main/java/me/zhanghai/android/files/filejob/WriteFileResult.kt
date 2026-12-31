/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

// Чем кончилась запись из редактора (WriteFileJob)
enum class WriteFileResult {
    WRITTEN,
    UNCHANGED, // ошибка или отмена, в файле — прежнее
    MAYBE_BROKEN, // ошибка или отмена, когда файл уже писался поверх: в нём может быть только часть
}
