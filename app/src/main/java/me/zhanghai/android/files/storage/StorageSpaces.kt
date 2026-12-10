/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.JavaFile
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.provider.common.StorageSpace
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.sftp.SftpPath
import me.zhanghai.android.files.provider.smb.SmbShareFileAttributes
import me.zhanghai.android.files.provider.smb.createSmbRootPath
import me.zhanghai.android.files.provider.webdav.WebDavPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.provider.sftp.client.Client as SftpClient
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient

// Место хранилища (владелец, 2026-12-06): строка на странице хранилища. Сервер сообщает: SMB — общая папка (место
// для пользователя), SFTP — раздел пути (statvfs@openssh.com), WebDAV — квота (RFC 4331); FTP — нет. Локальные — том
// по пути

private const val SPACE_TIMEOUT_MILLIS = 10_000L

// Есть ли у хранилища место: FTP не сообщает, SMB на весь сервер (без общей папки) — суммировать нечего, у «Внешнего
// хранилища» томов может быть несколько, Android/data и obb — та же внутренняя память, папка через системный выбор без
// пути — неизвестно где. Root — дерево разделов (системные только для чтения, /data, тома, /proc): одного числа нет,
// корень `/` — системный раздел, всегда «0 Б свободно» (владелец, 2026-12-11: скрываем)
internal fun isStorageSpaceSupported(storage: Storage): Boolean =
    when (storage) {
        is FtpServer -> false
        is SftpServer, is WebDavServer -> true
        is SmbServer -> storage.relativePath.isNotEmpty()
        is ExternalStorageVolumes, is AndroidAppDirectory, is FileSystemRoot -> false
        else -> storage.linuxPath != null
    }

// Блокирующий вызов; не удалось узнать — исключение, сервер не сообщает — null
@Throws(Exception::class)
internal fun readStorageSpace(storage: Storage): StorageSpace? =
    when (storage) {
        is SmbServer -> {
            val share = storage.relativePath.substringBefore('/')
            val attributes = storage.authority.createSmbRootPath().resolve(share)
                .readAttributes(BasicFileAttributes::class.java) as? SmbShareFileAttributes
            val totalSpace = attributes?.totalSpace()
            val freeSpace = attributes?.usableSpace()
            if (totalSpace != null && freeSpace != null) StorageSpace(totalSpace, freeSpace) else null
        }
        is SftpServer -> SftpClient.getSpace(storage.path as SftpPath)
        is WebDavServer -> WebDavClient.getSpace(storage.path as WebDavPath)
        is FtpServer -> null
        else -> storage.linuxPath?.let { localStorageSpace(it) }
    }

// Том по пути; не том (0 байт) — null
internal fun localStorageSpace(linuxPath: String): StorageSpace? {
    val totalSpace = JavaFile.getTotalSpace(linuxPath)
    if (totalSpace == 0L) return null
    return StorageSpace(totalSpace, JavaFile.getFreeSpace(linuxPath))
}

// «1,2 ТБ свободно из 4 ТБ»
internal fun StorageSpace.format(context: Context): String =
    context.getString(
        R.string.navigation_storage_subtitle_format,
        freeSpace.asFileSize().formatHumanReadable(context),
        totalSpace.asFileSize().formatHumanReadable(context),
    )

// «1,2 ТБ свободно» — под заголовком главного экрана: «из 4 ТБ» не влезает рядом с кнопками (владелец, 2026-12-11)
internal fun StorageSpace.formatFree(context: Context): String =
    context.getString(
        R.string.file_list_storage_free_space_format,
        freeSpace.asFileSize().formatHumanReadable(context),
    )

// Место на странице хранилища: при открытии — обычным путём (у сервера — через открытое соединение, новую проверку не
// запускает), по ↻ у локального — заново; проверка соединения кладёт сюда своё место. Хранилище берётся по id при
// каждом запросе — его могли поправить. Уход со страницы отменяет запрос: начатый вызов библиотеки дорабатывает в фоне,
// ответ отбрасывается
internal class StorageSpaceViewModel(private val storageId: Long) : ViewModel() {
    private val _state = MutableStateFlow(StorageSpaceState())
    val state: StateFlow<StorageSpaceState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        load()
    }

    fun load() {
        val storage = Settings.STORAGES.valueCompat.find { it.id == storageId } ?: return
        if (!isStorageSpaceSupported(storage)) return
        job?.cancel()
        _state.update { it.copy(isLoading = true) }
        job = viewModelScope.launch {
            // Сетевой вызов библиотеки (соединение с недоступным сервером) прерыванию не поддаётся, а withContext ждёт его
            // до конца — таймаут сработал бы, лишь когда соединение сдастся само (минута и больше). Поэтому вызов — вне
            // этой корутины, ждём только его ответа: таймаут и уход со страницы его бросают, он дорабатывает в фоне
            val request = CoroutineScope(Dispatchers.IO).async { readStorageSpace(storage) }
            val space = try {
                withTimeoutOrNull(SPACE_TIMEOUT_MILLIS) { request.await() }
            } catch (e: CancellationException) {
                request.cancel()
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Не удалось узнать место ${storage.description}", e)
                null
            }
            if (space == null) request.cancel()
            _state.update { StorageSpaceState(space ?: it.space, isLoading = false) }
        }
    }

    // Место из проверки соединения — свежее, чем идущий запрос
    fun setSpace(space: StorageSpace) {
        job?.cancel()
        _state.value = StorageSpaceState(space, isLoading = false)
    }

    companion object {
        private const val LOG_TAG = "StorageSpace"
    }
}

internal data class StorageSpaceState(val space: StorageSpace? = null, val isLoading: Boolean = false)
