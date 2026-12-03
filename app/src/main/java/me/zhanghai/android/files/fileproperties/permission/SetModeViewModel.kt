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
import kotlinx.coroutines.flow.update
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.util.toEnumSet

class SetModeViewModel(mode: Set<PosixFileModeBit>) : ViewModel() {
    private val _mode = MutableStateFlow(mode)
    val mode: StateFlow<Set<PosixFileModeBit>> = _mode.asStateFlow()

    fun toggleModeBit(modeBit: PosixFileModeBit) {
        _mode.update { mode -> mode.toEnumSet().apply { if (!remove(modeBit)) add(modeBit) } }
    }
}
