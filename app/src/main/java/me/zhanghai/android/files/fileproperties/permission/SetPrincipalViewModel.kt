/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.permission

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success

// The filter and the selection of the owner or group page; the users or groups themselves are read
// by the page (rememberMftlrsLoad). Was SetOwnerViewModel and SetGroupViewModel over LiveData.
internal class SetPrincipalViewModel : ViewModel() {
    private val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter.asStateFlow()

    private val _selectedId = MutableStateFlow<Int?>(null)
    val selectedId: StateFlow<Int?> = _selectedId.asStateFlow()

    fun setFilter(filter: String) {
        _filter.value = filter
    }

    fun select(id: Int) {
        _selectedId.value = id
    }
}

internal fun Stateful<List<PrincipalItem>>.filtered(filter: String): Stateful<List<PrincipalItem>> =
    if (this is Success && filter.isNotEmpty()) Success(value.filter { it.matches(filter) }) else this

private fun PrincipalItem.matches(filter: String): Boolean =
    (filter in id.toString() || (name != null && name.contains(filter, ignoreCase = true))
        || applicationInfos.any { it.packageName.contains(filter, ignoreCase = true) }
        || applicationLabels.any { it.contains(filter, ignoreCase = true) })
