/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties

import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.FileSystemException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.provider.common.createSymbolicLink
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.showToast
import java.io.IOException

class FilePropertiesFileViewModel(file: FileItem) : ViewModel() {
    private val _fileLiveData = FileLiveData(file)
    val fileLiveData: LiveData<Stateful<FileItem>>
        get() = _fileLiveData

    fun reload() {
        _fileLiveData.loadValue()
    }

    // Новая цель ссылки — строка как есть. Ошибка — тостом, после — свойства перечитываются
    fun changeSymbolicLinkTarget(path: Path, target: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { replaceSymbolicLink(path, target) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // не только IOException: провайдер бросает и UnsupportedOperationException
                e.printStackTrace()
                val reason = (e as? FileSystemException)?.reason ?: e.message ?: e.javaClass.simpleName
                application.showToast(
                    application.getString(R.string.file_properties_basic_change_symbolic_link_target_error_format, reason)
                )
            }
            reload()
        }
    }

    override fun onCleared() {
        _fileLiveData.close()
    }
}

// Новая ссылка рядом под временным именем, затем переименование поверх старой: не создалась — старая цела
@Throws(IOException::class)
private fun replaceSymbolicLink(path: Path, target: String) {
    val temporaryPath = path.parent.resolve(".${path.fileName}.mftlrs-tmp")
    temporaryPath.createSymbolicLink(target.toByteString())
    try {
        temporaryPath.moveTo(path, StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS)
    } catch (e: Exception) {
        runCatching { temporaryPath.deleteIfExists() }
        throw e
    }
}