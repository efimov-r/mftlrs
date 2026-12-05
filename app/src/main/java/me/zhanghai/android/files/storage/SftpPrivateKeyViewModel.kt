/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.provider.common.readAllBytes
import me.zhanghai.android.files.provider.common.size
import java.io.IOException

// Закрытый ключ SFTP из файла (значок у поля ключа) — ViewModel страницы: текст уходит в поле, ошибка — под полем
class SftpPrivateKeyViewModel : ViewModel() {
    private val _state = MutableStateFlow(SftpPrivateKeyState())
    val state: StateFlow<SftpPrivateKeyState> = _state.asStateFlow()

    fun read(file: Path) {
        if (_state.value.isReading) return
        _state.value = SftpPrivateKeyState(isReading = true)
        viewModelScope.launch {
            _state.value = try {
                val text = runInterruptible(Dispatchers.IO) {
                    val size = file.size()
                    if (size > MAX_FILE_SIZE) throw IOException("Private key file size $size is too large")
                    String(file.readAllBytes())
                }
                SftpPrivateKeyState(text = text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Не удалось прочитать ключ из $file", e)
                SftpPrivateKeyState(isError = true)
            }
        }
    }

    fun consume() {
        _state.update { it.copy(text = null, isError = false) }
    }

    companion object {
        private const val LOG_TAG = "SftpPrivateKey"
        private const val MAX_FILE_SIZE = 1024 * 1024L
    }
}

data class SftpPrivateKeyState(
    val isReading: Boolean = false,
    val text: String? = null, // прочитано — в поле, потом consume()
    val isError: Boolean = false,
)
