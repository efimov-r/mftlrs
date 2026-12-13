/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.util.valueCompat
import java.io.File

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
private const val ROOT_PRIMARY = "primary"
private const val ROOT_HOME = "home" // «Документы» в памяти устройства: так их показывает системный выбор

// Где начать выбор для другого приложения по его подсказке: папка; подсказан файл — его папка и сам файл (подсветить)
class PickStart(val directory: Path, val revealFile: Path?)

// Подсказка вызывающего приложения (DocumentsContract.EXTRA_INITIAL_URI) — документ или дерево ExternalStorageProvider:
// память устройства и карты. Другие поставщики (загрузки, медиатека, облака) в путь не переводятся; подсказанного нет
// или к нему нет доступа — тоже null: дальше по порядку (decisions.md, «Стартовая папка выбора…»). Проверка — java.io:
// не уйдёт в root-процесс
fun Uri.toPickStartOrNull(): PickStart? {
    if (authority != EXTERNAL_STORAGE_AUTHORITY) return null
    val documentId = documentIdOrNull() ?: return null
    val separator = documentId.indexOf(':')
    if (separator == -1) return null
    val rootId = documentId.substring(0, separator)
    val relativePath = documentId.substring(separator + 1)
    val root = rootDirectory(rootId) ?: return null
    val file = if (relativePath.isEmpty()) root else File(root, relativePath)
    return when {
        file.isDirectory -> PickStart(Paths.get(file.path), null)
        file.isFile -> file.parentFile?.let { PickStart(Paths.get(it.path), Paths.get(file.path)) }
        else -> null
    }
}

// Документ внутри дерева или само дерево (выбор папки подсказывают и так, и так)
private fun Uri.documentIdOrNull(): String? =
    try {
        DocumentsContract.getDocumentId(this)
    } catch (e: IllegalArgumentException) {
        try {
            DocumentsContract.getTreeDocumentId(this)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

private fun rootDirectory(rootId: String): File? {
    val volumes = StorageVolumeListLiveData.valueCompat
    return when (rootId) {
        ROOT_PRIMARY -> volumes.find { it.isPrimary }?.pathFileCompat
        ROOT_HOME -> volumes.find { it.isPrimary }?.pathFileCompat
            ?.let { File(it, Environment.DIRECTORY_DOCUMENTS) }
        else -> volumes.find { it.uuid.equals(rootId, ignoreCase = true) }?.pathFileCompat
    }
}
