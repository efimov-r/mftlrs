/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import java8.nio.file.Path
import me.zhanghai.android.files.navigation.NavigationRootMapLiveData
import me.zhanghai.android.files.util.valueCompat

// linkPathsLiveData — какие папки цепочки пути символические ссылки (проверяет FileListViewModel в фоне)
class BreadcrumbLiveData(
    private val trailLiveData: LiveData<TrailData>,
    private val linkPathsLiveData: LiveData<Set<Path>>,
) : MediatorLiveData<BreadcrumbData>() {
    init {
        addSource(trailLiveData) { loadValue() }
        addSource(NavigationRootMapLiveData) { loadValue() }
        addSource(linkPathsLiveData) { loadValue() }
    }

    private fun loadValue() {
        val trailData = trailLiveData.value ?: return
        value = breadcrumbData(trailData, NavigationRootMapLiveData.valueCompat, linkPathsLiveData.value.orEmpty())
    }
}
