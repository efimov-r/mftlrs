/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.zhanghai.android.files.log.Logger

private val log = Logger("Pages")

// Стек страниц одного окна: записи снизу вверх, пустой — окно закрыто. Обычная логика без Compose: хранится там, где
// окно открывают и закрывают (например, FileListViewModel), и передаётся контейнеру — глобальных стеков нет. Одна
// страница может лежать в стеке дважды: записи различает id. id стека — часть ключей состояния записей: одна страница в
// двух стеках не делит поля и ViewModel
class MftlrsPageStack(val id: String) {
    private val _entries = MutableStateFlow<List<MftlrsPageEntry>>(emptyList())
    val entries: StateFlow<List<MftlrsPageEntry>> = _entries.asStateFlow()

    // Результаты страниц (MftlrsPageScope.backWithResult): id записи, которой отдали, → значение. Запись забирает его
    // takeResult; ушла из стека — результат снимается
    private val _results = MutableStateFlow<Map<Long, Any>>(emptyMap())
    val results: StateFlow<Map<Long, Any>> = _results.asStateFlow()

    private var nextEntryId = 0L

    val top: MftlrsPageEntry?
        get() = _entries.value.lastOrNull()

    val isOpen: Boolean
        get() = _entries.value.isNotEmpty()

    // Окно заново с этой страницей; прежние снимаются
    fun reset(page: MftlrsPage) {
        setEntries(listOf(newEntry(page)))
    }

    fun open(page: MftlrsPage) {
        val entry = newEntry(page)
        _entries.update { it + entry }
        logEntries()
    }

    // С первой страницы — закрыть
    fun back() {
        setEntries(_entries.value.dropLast(1))
    }

    // Снять страницы сверху вместе с этой (последней такой в стеке): после добавления сервера уходит и «Добавить
    // хранилище». Её нет — стек как был, false
    fun backPast(page: MftlrsPage): Boolean {
        val index = _entries.value.indexOfLast { it.page == page }
        if (index == -1) return false
        setEntries(_entries.value.take(index))
        return true
    }

    fun close() {
        setEntries(emptyList())
    }

    // Снять всё выше первой страницы: окно стека с постоянным корнем (MftlrsRootPageContainer) закрывается
    fun backToRoot() {
        setEntries(_entries.value.take(1))
    }

    // Результат записи под entryId — той, что её открыла; под ней ничего — некому
    fun putResultBelow(entryId: Long, result: Any) {
        val entries = _entries.value
        val target = entries.getOrNull(entries.indexOfFirst { it.id == entryId } - 1) ?: return
        _results.update { it + (target.id to result) }
    }

    fun takeResult(entryId: Long): Any? {
        val result = _results.value[entryId] ?: return null
        _results.update { it - entryId }
        return result
    }

    private fun setEntries(entries: List<MftlrsPageEntry>) {
        _entries.value = entries
        logEntries()
        if (_results.value.isEmpty()) return
        val ids = entries.mapTo(HashSet()) { it.id }
        _results.update { results -> results.filterKeys { it in ids } }
    }

    private fun newEntry(page: MftlrsPage) = MftlrsPageEntry(nextEntryId++, page)

    // Только debug: какие страницы в окне — по нему видно, в каком окне что случилось
    private fun logEntries() {
        log.d {
            val entries = _entries.value
            if (entries.isEmpty()) {
                "Окно $id закрыто"
            } else {
                "Окно $id: " + entries.joinToString(" → ") { it.page.javaClass.simpleName }
            }
        }
    }
}

// id растёт с каждой новой записью стека: по нему контейнер понимает, вперёд сменилась страница или назад
data class MftlrsPageEntry(val id: Long, val page: MftlrsPage)
