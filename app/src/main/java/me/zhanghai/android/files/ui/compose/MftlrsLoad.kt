/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import android.os.SystemClock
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
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success

private val log = Logger("Load")

// Данные блока страницы (был FilePropertiesLoadViewModel): read — в фоне (Dispatchers.IO). Прочитанное хранится, пока
// жива запись страницы; новая версия читается заново, прежнее видно до конца чтения. Не прочиталась — ошибка вместо
// прежнего: оно от старой версии (владелец, 2026-12-29)
private class LoadViewModel<T>(private val key: String) : ViewModel() {
    private val _state = MutableStateFlow<Stateful<T>?>(null)
    val state: StateFlow<Stateful<T>?> = _state.asStateFlow()

    private var job: Job? = null
    private var version: Any? = null // версия того, что в state или читается

    // Та же версия уже прочитана или читается — ничего; ошибка — читается снова. read — из той же композиции, что и
    // version: ViewModel не держит функцию с первого показа, иначе читал бы захваченные тогда данные
    fun load(version: Any, read: suspend () -> T) {
        if (version == this.version && (job?.isActive == true || _state.value is Success)) return

        job?.cancel()
        this.version = version
        _state.value = Loading(_state.value?.value)
        job = viewModelScope.launch {
            val startMillis = SystemClock.uptimeMillis()
            _state.value = try {
                Success(withContext(Dispatchers.IO) { read() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w(e) { "«$key» не прочитан" }
                Failure(null, e)
            }
            log.d { "«$key»: чтение ${SystemClock.uptimeMillis() - startMillis} мс" }
        }
    }

    // Недочитанное бросается: следующий показ прочитает заново, до тех пор видно прежнее
    fun cancel() {
        if (job?.isActive != true) return
        job?.cancel()
        job = null
        version = null
        _state.value = _state.value?.value?.let { Success(it) }
    }
}

// Данные блока страницы — только так: читает, пока блок в композиции, и заново при смене version; ушёл из композиции —
// недочитанное отменяется. Блокирующее чтение файла — в runInterruptible: файловые ФС останавливаются по
// Thread.interrupted. key — свой у каждого блока: ViewModel блоков лежат в одном хранилище записи страницы. Показывать
// — MftlrsStatefulContent
@Composable
fun <T> rememberMftlrsLoad(key: String, version: Any, read: suspend () -> T): Stateful<T>? {
    @Suppress("UNCHECKED_CAST")
    val viewModel = viewModel<LoadViewModel<*>>(key = "load:$key") { LoadViewModel<T>(key) } as LoadViewModel<T>
    val stateful by viewModel.state.collectAsState()

    DisposableEffect(viewModel, version) {
        viewModel.load(version, read)
        onDispose { viewModel.cancel() }
    }
    return stateful
}
