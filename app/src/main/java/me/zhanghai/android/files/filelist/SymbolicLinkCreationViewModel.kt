/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.file.SymbolicLinkFailure
import me.zhanghai.android.files.file.createSymbolicLinks

private const val CREATE_LINKS_TIMEOUT_MILLIS = 15_000L // окно больше не ждёт хранилище

// Создание ссылок из окна: «Создать ссылки здесь» и «+» → «Ссылка». Своя у записи стека страниц (viewModel() в
// странице): окно закрыли — результат никому не нужен. Ссылка — один системный вызов, поэтому не фоновая операция:
// окно ждёт и показывает ошибку само. Сетевой вызов не прервать — окно ждёт не дольше CREATE_LINKS_TIMEOUT_MILLIS,
// вызов идёт дальше в фоне
internal class SymbolicLinkCreationViewModel : ViewModel() {
    private val _creation = MutableStateFlow(SymbolicLinkCreation())
    val creation: StateFlow<SymbolicLinkCreation> = _creation.asStateFlow()

    // name — только при одной цели, иначе имена целей
    fun create(targets: List<Path>, directory: Path, name: String?, isRelative: Boolean) {
        val creation = _creation.value
        if (creation.isCreating || creation.isCreated) return

        _creation.value = creation.copy(isCreating = true, error = null)
        viewModelScope.launch {
            val failures = createWaiting(targets, directory, name, isRelative)
            _creation.value = when {
                failures == null -> SymbolicLinkCreation(
                    error = CreateSymbolicLinksError(emptyList(), 0, null),
                    retryTargets = targets,
                )
                failures.isEmpty() -> SymbolicLinkCreation(isCreated = true)
                else -> SymbolicLinkCreation(
                    error = CreateSymbolicLinksError(failures.map { it.name }, targets.size, failures.first().exception),
                    retryTargets = failures.map { it.target }, // «Повторить» — только несозданные
                )
            }
        }
    }

    // Поля изменились: прежняя ошибка уходит
    fun clearError() {
        _creation.update { if (it.error == null) it else it.copy(error = null) }
    }

    // null — хранилище не ответило за CREATE_LINKS_TIMEOUT_MILLIS
    private suspend fun createWaiting(
        targets: List<Path>,
        directory: Path,
        name: String?,
        isRelative: Boolean,
    ): List<SymbolicLinkFailure>? {
        // Не дочерняя: по таймауту окно перестаёт ждать, а вызов идёт дальше
        val creation = viewModelScope.async(Dispatchers.IO) {
            createSymbolicLinks(targets, directory, name, isRelative)
        }
        return withTimeoutOrNull(CREATE_LINKS_TIMEOUT_MILLIS) { creation.await() }
    }
}

// isCreating — ждём хранилище, «Создать» работает (крутилка); error — что не вышло, окно остаётся; isCreated — все
// созданы, окно закрывается; retryTargets — цели для «Повторить» (null — все)
internal data class SymbolicLinkCreation(
    val isCreating: Boolean = false,
    val error: CreateSymbolicLinksError? = null,
    val isCreated: Boolean = false,
    val retryTargets: List<Path>? = null,
)

// failedNames пуст — хранилище не ответило за CREATE_LINKS_TIMEOUT_MILLIS, ссылки могли не создаться; exception тогда
// null, иначе — первая ошибка
internal data class CreateSymbolicLinksError(
    val failedNames: List<String>,
    val totalCount: Int,
    val exception: Exception?,
)
