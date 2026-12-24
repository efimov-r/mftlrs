/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.archiveAddPassword
import me.zhanghai.android.files.provider.archive.archiveTryPassword
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.isRunning

private val log = Logger("FileJob")

// Проверка пароля в самом окне: неверный — окно остаётся, а не закрывается и не выходит заново
internal class FileJobPasswordViewModel : ViewModel() {
    private val _checkState = MutableStateFlow<ActionState<String, Boolean>>(ActionState.Ready())
    val checkState = _checkState.asStateFlow() // аргумент — пароль, результат — подошёл ли

    fun check(file: Path, password: String) {
        if (_checkState.value.isRunning) return

        _checkState.value = ActionState.Running(password)
        viewModelScope.launch {
            _checkState.value = try {
                val isCorrect = runInterruptible(Dispatchers.IO) { file.archiveTryPassword(password) }
                log.d { "Пароль архива: ${if (isCorrect) "подошёл" else "не подошёл"}" }
                ActionState.Success(password, isCorrect)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Архив не прочитался — покажет сама операция, когда продолжит; пароль ей пригодится
                log.w(e) { "Пароль архива не проверен: ${file.toLogString()}" }
                file.archiveAddPassword(password)
                ActionState.Error(password, e)
            }
        }
    }
}
