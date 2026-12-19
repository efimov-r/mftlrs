/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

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
import me.zhanghai.android.files.log.Logger

private val log = Logger("SmbSearch")

// Поиск SMB-серверов для страницы «Добавить SMB сервер»: сначала — сеть телефона (PhoneNetwork), потом поиск NetBIOS по
// её подсети и mDNS; начинается сразу, «Обновить» — заново с проверкой сети. Сама при смене сети не обновляется
// (владелец). Находки сводятся в строки по адресу (mergeLanSmbServers). Найденные прошлым поиском остаются, пока идёт
// новый (список не прыгает), не найденные снова — убираются в конце; искать негде (только мобильная сеть, нет сети) —
// список пуст, поиска нет. Стоп (тап по крутящемуся «Обновить») — найденное остаётся, прошлые тоже: поиск не дошёл до
// конца. Страница ушла — поиск отменяется вместе с ViewModel
internal class LanSmbServerSearchViewModel : ViewModel() {
    private val _state = MutableStateFlow(LanSmbServerSearchState())
    val state: StateFlow<LanSmbServerSearchState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        search()
    }

    fun search() {
        job?.cancel()
        _state.update { it.copy(isSearching = true, isStopped = false) }
        job = viewModelScope.launch {
            val network = withContext(Dispatchers.IO) { PhoneNetwork.read() }
            val addresses = withContext(Dispatchers.Default) { network.searchAddresses() }
            if (addresses == null) {
                _state.value = LanSmbServerSearchState(network, emptyList(), isSearching = false)
                return@launch
            }
            val previous = _state.value.servers
            _state.value = LanSmbServerSearchState(network, previous, isSearching = true)
            val findings = mutableListOf<LanSmbServerFinding>()
            var isFinished = false
            try {
                LanSmbServerSearch.search(addresses).collect {
                    findings += it
                    val servers = lanSmbServerRows(previous, mergeLanSmbServers(findings, network.subnet), false)
                    _state.value = LanSmbServerSearchState(network, servers, isSearching = true)
                }
                isFinished = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w(e) { "Поиск SMB-серверов прерван" }
            }
            val servers = lanSmbServerRows(previous, mergeLanSmbServers(findings, network.subnet), isFinished)
            _state.value = LanSmbServerSearchState(network, servers, isSearching = false)
        }
    }

    // В state уже строки со всеми находками и прошлыми серверами (lanSmbServerRows без конца поиска)
    fun stop() {
        if (!_state.value.isSearching) return
        job?.cancel()
        _state.update { it.copy(isSearching = false, isStopped = true) }
        log.d { "Поиск SMB-серверов остановлен: ${_state.value.servers.size} шт." }
    }
}

internal data class LanSmbServerSearchState(
    val network: PhoneNetwork? = null, // null — ещё проверяется
    val servers: List<LanSmbServer> = emptyList(),
    val isSearching: Boolean = false,
    val isStopped: Boolean = false, // остановлен до конца — «не найдены» не говорим
)
