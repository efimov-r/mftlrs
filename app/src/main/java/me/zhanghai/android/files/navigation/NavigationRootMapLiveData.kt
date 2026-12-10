/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.navigation

import androidx.lifecycle.MediatorLiveData
import java8.nio.file.Path
import me.zhanghai.android.files.util.valueCompat

// The storage roots for the breadcrumbs and the title: the roots of the places, and Root even if it's
// hidden there.
object NavigationRootMapLiveData : MediatorLiveData<Map<Path, NavigationRoot>>() {
    init {
        // Initialize value before we have any active observer.
        loadValue()
        addSource(NavigationItemListLiveData) { loadValue() }
    }

    private fun loadValue() {
        val roots = NavigationItemListLiveData.valueCompat
            .mapNotNull { it as? NavigationRoot }
            .toMutableList()
        hiddenFileSystemRoot?.let { roots.add(it) }
        value = roots.associateBy { it.path }
    }
}
