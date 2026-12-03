/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success

// Данные раздела «Свойств»: read — в фоне, с прерыванием потока при отмене (файловые ФС останавливаются по
// Thread.interrupted). Прочитанное хранится до закрытия «Свойств»; новая версия файла — читается заново, прежнее видно
// до конца чтения
internal class FilePropertiesLoadViewModel<T>(private val read: () -> T) : ViewModel() {
    private val _state = MutableStateFlow<Stateful<T>?>(null)
    val state: StateFlow<Stateful<T>?> = _state.asStateFlow()

    private var job: Job? = null
    private var version: Any? = null // версия файла того, что в state или читается

    // Та же версия уже прочитана или читается — ничего; ошибка — читается снова
    fun load(version: Any) {
        if (version == this.version && (job?.isActive == true || _state.value is Success)) return

        job?.cancel()
        this.version = version
        val oldValue = _state.value?.value
        _state.value = Loading(oldValue)
        job = viewModelScope.launch {
            _state.value = try {
                Success(runInterruptible(Dispatchers.IO) { read() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Failure(oldValue, e)
            }
        }
    }

    // Недочитанное бросается: следующее раскрытие прочитает заново, до тех пор видно прежнее
    fun cancel() {
        if (job?.isActive != true) return
        job?.cancel()
        job = null
        version = null
        _state.value = _state.value?.value?.let { Success(it) }
    }
}

// Читает данные раздела, пока он раскрыт (в композиции), и заново при смене version; свернули — недочитанное
// прерывается. key — свой у каждого раздела: ViewModel разделов лежат в одном хранилище записи
@Composable
internal fun <T> rememberFilePropertiesLoad(key: String, version: Any, read: () -> T): Stateful<T>? {
    @Suppress("UNCHECKED_CAST")
    val viewModel = viewModel<FilePropertiesLoadViewModel<*>>(key = key) {
        FilePropertiesLoadViewModel(read)
    } as FilePropertiesLoadViewModel<T>
    val stateful by viewModel.state.collectAsState()

    DisposableEffect(viewModel, version) {
        viewModel.load(version)
        onDispose { viewModel.cancel() }
    }
    return stateful
}

// Версия содержимого файла: сменилась — данные разделов и суммы устарели
internal val FileItem.contentVersion: Any
    get() = attributes.size() to attributes.lastModifiedTime()
