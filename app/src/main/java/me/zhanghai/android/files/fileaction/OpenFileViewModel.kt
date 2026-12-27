/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileaction

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.document.getDocumentUri
import me.zhanghai.android.files.ui.compose.LOAD_SPINNER_DELAY_MILLIS
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException

private val log = Logger("Files")

// Ярлык файла из папки другого приложения (SAF): адрес файла — в фоне. По id из ярлыка — один запрос; id не подошёл
// (файл перенесли, переименовали) — поиск по имени: приложение перечисляет всю папку, а это секунды
internal class OpenFileViewModel : ViewModel() {
    private val _uri = MutableStateFlow<Stateful<Uri>>(Loading(null))
    val uri: StateFlow<Stateful<Uri>> = _uri.asStateFlow()

    private val _isSpinnerShown = MutableStateFlow(false)
    val isSpinnerShown: StateFlow<Boolean> = _isSpinnerShown.asStateFlow()

    private var job: Job? = null

    fun find(path: Path, documentId: String?) {
        if (job != null) return // после поворота — прежний поиск
        job = viewModelScope.launch {
            val spinnerJob = launch {
                delay(LOAD_SPINNER_DELAY_MILLIS)
                _isSpinnerShown.value = true
            }

            val startMillis = SystemClock.uptimeMillis()
            _uri.value = try {
                Success(runInterruptible(Dispatchers.IO) { path.getDocumentUri(documentId) })
            } catch (e: IOException) {
                ensureActive()
                log.w(e) { "Ярлык: файл не найден: ${path.toLogString()}" }
                Failure(null, e)
            }
            log.d { "Ярлык: ответ через ${SystemClock.uptimeMillis() - startMillis} мс" }
            spinnerJob.cancel()
        }
    }
}
