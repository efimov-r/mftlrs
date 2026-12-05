/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Поиск SMB-серверов для страницы «Добавить SMB сервер»: сначала — сеть телефона (PhoneNetwork), потом поиск по её
// подсети; начинается сразу, «Обновить» — заново с проверкой сети. Сама при смене сети не обновляется (владелец).
// Найденные прошлым поиском остаются, пока идёт новый (список не прыгает), не найденные снова — убираются в конце;
// искать негде (только мобильная сеть, нет сети) — список пуст, поиска нет. Страница ушла — поиск отменяется вместе с
// ViewModel
internal class LanSmbServerSearchViewModel : ViewModel() {
    private val _state = MutableStateFlow(LanSmbServerSearchState())
    val state: StateFlow<LanSmbServerSearchState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        search()
    }

    fun search() {
        job?.cancel()
        _state.update { it.copy(isSearching = true) }
        job = viewModelScope.launch {
            val network = withContext(Dispatchers.IO) { PhoneNetwork.read() }
            val addresses = withContext(Dispatchers.Default) { network.searchAddresses() }
            if (addresses == null) {
                _state.value = LanSmbServerSearchState(network, emptyList(), isSearching = false)
                return@launch
            }
            val servers = LinkedHashSet(_state.value.servers) // порядок — как находились
            _state.value = LanSmbServerSearchState(network, servers.toList(), isSearching = true)
            val found = mutableSetOf<LanSmbServer>()
            try {
                LanSmbServerSearch.search(addresses).collect {
                    found += it
                    if (servers.add(it)) {
                        _state.value = LanSmbServerSearchState(network, servers.toList(), isSearching = true)
                    }
                }
                servers.retainAll(found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Поиск SMB-серверов прерван", e)
            }
            _state.value = LanSmbServerSearchState(network, servers.toList(), isSearching = false)
        }
    }

    companion object {
        private const val LOG_TAG = "LanSmbServerSearch"
    }
}

internal data class LanSmbServerSearchState(
    val network: PhoneNetwork? = null, // null — ещё проверяется
    val servers: List<LanSmbServer> = emptyList(),
    val isSearching: Boolean = false,
)
