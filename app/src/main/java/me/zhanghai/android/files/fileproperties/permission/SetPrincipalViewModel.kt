/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.permission

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success

// The users or groups for the owner or group page, read once when the page opens; the selection
// and the filter. Was SetOwnerViewModel and SetGroupViewModel over LiveData.
internal class SetPrincipalViewModel(type: PrincipalType) : ViewModel() {
    private val _principals = MutableStateFlow<Stateful<List<PrincipalItem>>>(Loading(null))
    val principals: StateFlow<Stateful<List<PrincipalItem>>> = _principals.asStateFlow()

    private val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter.asStateFlow()

    val filteredPrincipals: StateFlow<Stateful<List<PrincipalItem>>> =
        combine(_principals, _filter) { principals, filter -> principals.filtered(filter) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, _principals.value)

    private val _selectedId = MutableStateFlow<Int?>(null)
    val selectedId: StateFlow<Int?> = _selectedId.asStateFlow()

    init {
        viewModelScope.launch {
            _principals.value = try {
                Success(runInterruptible(Dispatchers.IO) { readPrincipals(type) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Failure(null, e)
            }
        }
    }

    fun setFilter(filter: String) {
        _filter.value = filter
    }

    fun select(id: Int) {
        _selectedId.value = id
    }
}

private fun Stateful<List<PrincipalItem>>.filtered(filter: String): Stateful<List<PrincipalItem>> =
    if (this is Success && filter.isNotEmpty()) Success(value.filter { it.matches(filter) }) else this

private fun PrincipalItem.matches(filter: String): Boolean =
    (filter in id.toString() || (name != null && filter in name)
        || applicationInfos.any { filter in it.packageName }
        || applicationLabels.any { filter in it })
