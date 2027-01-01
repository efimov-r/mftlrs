/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.documents

import android.content.Context
import android.provider.DocumentsContract
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.AndroidAppDirectory
import me.zhanghai.android.files.storage.DocumentTreeNames
import me.zhanghai.android.files.storage.ExternalStorageVolumes
import me.zhanghai.android.files.storage.FileSystemRoot
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.storage.mountedExternalStorageVolumes
import me.zhanghai.android.files.util.valueCompat

private val log = Logger("Documents")

// Хранилище в системном выборе файлов: папка path, с которой оно начинается; title читается только для списка хранилищ
internal class DocumentRoot(
    val storageId: Long,
    val path: Path,
    val isLocal: Boolean, // файлы на самом телефоне: приложение могло попросить только такие
    private val name: (Context) -> String,
) {
    val documentId: String
        get() = DocumentId.of(storageId, path).toString()

    fun getName(context: Context): String = name(context)
}

// Папка или файл и хранилище, через которое его открыли
internal class RootedDocument(val root: DocumentRoot, val path: Path)

// Без сети: только настройки и тома. Спрашивает систему — не в главном потоке
internal val documentRoots: List<DocumentRoot>
    get() = Settings.STORAGES.valueCompat.flatMap { it.documentRoots }

// Выключен переключатель — корней нет: закрыт и доступ, который приложение получило раньше. «Внешнее хранилище» — каждый
// том отдельно; Root, Android/data и obb — только когда mftlrs может их прочитать
private val Storage.documentRoots: List<DocumentRoot>
    get() = when {
        !isInSystemPicker -> emptyList()
        this is ExternalStorageVolumes -> mountedExternalStorageVolumes.map { volume ->
            DocumentRoot(id, Paths.get(volume.pathCompat), isLocal = true) { volume.getDescription(it) }
        }
        this is AndroidAppDirectory ->
            if (getAccess().isInsideApp) listOf(documentRoot(directoryPath)) else emptyList()
        this is FileSystemRoot && Settings.CLOSED_FOLDER_ACCESS.valueCompat == ClosedFolderAccess.ORDINARY ->
            emptyList()
        else -> listOf(documentRoot(path!!))
    }

private fun Storage.documentRoot(path: Path): DocumentRoot =
    DocumentRoot(id, path, isLocal = linuxPath != null) { getName(it) }

// null — хранилища нет, оно выключено или адрес не наш
internal fun findDocument(documentId: String): RootedDocument? {
    val id = DocumentId.parse(documentId) ?: return null
    val storage = Settings.STORAGES.valueCompat.find { it.id == id.storageId } ?: return null
    return storage.documentRoots.firstNotNullOfOrNull { root ->
        id.pathIn(root.path)?.let { RootedDocument(root, it) }
    }
}

// Хранилища для системного выбора сменились — он перечитает список
internal fun observeDocumentRoots() {
    val uri = DocumentsContract.buildRootsUri(BuildConfig.DOCUMENTS_PROVIDER_AUTHORITY)
    var isReady = false // observeForever сразу отдаёт нынешнее значение — это не смена
    val sources = listOf(
        Settings.STORAGES, StorageVolumeListLiveData, Settings.CLOSED_FOLDER_ACCESS, DocumentTreeNames.changes,
    )
    for (source in sources) {
        source.observeForever {
            if (!isReady) return@observeForever
            log.d { "Хранилища для системного выбора: сменились" }
            contentResolver.notifyChange(uri, null)
        }
    }
    isReady = true
}
