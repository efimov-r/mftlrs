/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import java8.nio.file.Path
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.navigation.NavigationRoot
import me.zhanghai.android.files.navigation.NavigationRootMapLiveData
import me.zhanghai.android.files.provider.archive.isArchivePath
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
        val navigationRootMap = NavigationRootMapLiveData.valueCompat
        val linkPaths = linkPathsLiveData.value.orEmpty()
        val paths = mutableListOf<Path>()
        val nameProducers = mutableListOf<(Context) -> String>()
        var selectedIndex = trailData.currentIndex
        var root: NavigationRoot? = null
        for (path in trailData.trail) {
            val navigationRoot = navigationRootMap[path]
            val itemCount = nameProducers.size
            if (navigationRoot != null && selectedIndex >= itemCount) {
                selectedIndex -= itemCount
                paths.clear()
                paths.add(navigationRoot.path)
                nameProducers.clear()
                nameProducers.add { navigationRoot.getName(it) }
                root = navigationRoot
            } else {
                paths.add(path)
                nameProducers.add { path.name }
            }
        }
        val linkIndexes = paths.indices.filterTo(mutableSetOf()) { paths[it] in linkPaths }
        // Корень архива — путь архива без родителя; архив в архиве — у каждого свой
        val archiveIndexes = paths.indices.filterTo(mutableSetOf()) {
            paths[it].isArchivePath && paths[it].parent == null
        }
        // A jump to "/" is remembered everywhere (all is inside it): "Back" returns to a jump only in
        // its target, and goes up by the entry (the internal storage tapped in the places: its root
        // exits).
        val canNavigateBack = trailData.canNavigateBack({ it in navigationRootMap }, selectedIndex)
        value = BreadcrumbData(
            paths, nameProducers, selectedIndex, trailData.hasJump, root, canNavigateBack, linkIndexes,
            archiveIndexes,
        )
    }
}
