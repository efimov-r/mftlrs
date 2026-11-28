/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Стек страниц одного окна: записи снизу вверх, пустой — окно закрыто. Обычная логика без Compose: хранится там, где
// окно открывают и закрывают (например, FileListViewModel), и передаётся контейнеру — глобальных стеков нет. Одна
// страница может лежать в стеке дважды: записи различает id. id стека — часть ключей состояния записей: одна страница в
// двух стеках не делит поля и ViewModel
class MftlrsPageStack(val id: String) {
    private val _entries = MutableStateFlow<List<MftlrsPageEntry>>(emptyList())
    val entries: StateFlow<List<MftlrsPageEntry>> = _entries.asStateFlow()

    private var nextEntryId = 0L

    val top: MftlrsPageEntry?
        get() = _entries.value.lastOrNull()

    val isOpen: Boolean
        get() = _entries.value.isNotEmpty()

    // Окно заново с этой страницей; прежние снимаются
    fun reset(page: MftlrsPage) {
        _entries.value = listOf(newEntry(page))
    }

    fun open(page: MftlrsPage) {
        val entry = newEntry(page)
        _entries.update { it + entry }
    }

    // С первой страницы — закрыть
    fun back() {
        _entries.update { it.dropLast(1) }
    }

    fun close() {
        _entries.value = emptyList()
    }

    // Снять всё выше первой страницы: окно стека с постоянным корнем (MftlrsRootPageContainer) закрывается
    fun backToRoot() {
        _entries.update { it.take(1) }
    }

    private fun newEntry(page: MftlrsPage) = MftlrsPageEntry(nextEntryId++, page)
}

// id растёт с каждой новой записью стека: по нему контейнер понимает, вперёд сменилась страница или назад
data class MftlrsPageEntry(val id: Long, val page: MftlrsPage)
