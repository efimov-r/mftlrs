/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import java8.nio.file.Path
import me.zhanghai.android.files.settings.FileViewType

// Что главный экран показал в кадре: верхняя панель, текущая крошка, список, сдвиг папок. По смене снимков журнал видит,
// в каком кадре меняется каждая часть, и ловит рассинхрон (FileListScreenTrace)
internal data class FileListScreenSnapshot(
    val crumbPath: Path?,
    val isSearchBar: Boolean, // на верхней панели — поле поиска
    val listDirectory: Path?, // чей список
    val isSearchList: Boolean, // список — результаты поиска
    val fileCount: Int,
    val isLoading: Boolean,
    val isRefreshing: Boolean,
    val hasError: Boolean,
    val viewType: FileViewType,
    val transition: FolderTransitionKind?,
    val isTransitionHolding: Boolean, // сдвиг ждёт новую папку: на месте прежняя или соседняя
)

// Части экрана в одном кадре — от разных папок или поиска: текст для журнала; null — согласованы. Во время сдвига и
// свайпа на экране две папки нарочно — не проверяется (короткий сдвиг — уже новая папка, проверяется). Под открытым полем
// поиска без запроса — список открытой папки: это не рассинхрон
internal fun FileListScreenSnapshot.mismatch(): String? {
    if (transition != null && transition != FolderTransitionKind.SHIFT) return null
    return when {
        isSearchList && !isSearchBar -> "результаты поиска под обычной панелью"
        listDirectory != null && crumbPath != null && listDirectory != crumbPath -> "крошка и список — разные папки"
        else -> null
    }
}
