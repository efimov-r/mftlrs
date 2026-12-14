/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import android.content.Context
import java8.nio.file.Path
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.navigation.NavigationRoot
import me.zhanghai.android.files.provider.archive.isArchivePath

data class BreadcrumbData(
    val paths: List<Path>,
    val nameProducers: List<(Context) -> String>,
    val selectedIndex: Int,
    // "Back" also goes to a jump, see TrailData.
    val hasJump: Boolean = false,
    // The storage of the first breadcrumb: its icon instead of the name, the title of the screen; null
    // if the first breadcrumb isn't a storage root.
    val root: NavigationRoot? = null,
    // "Back" goes up or to a jump; above the storage root, if came from above it (see TrailData).
    val canNavigateBack: Boolean = false,
    // Крошки — символические ссылки: значок у имени. Пусто, пока не проверено (проверка в фоне)
    val linkIndexes: Set<Int> = emptySet(),
    // Крошки — корень архива (сам архив, внутри которого путь): значок архива у имени
    val archiveIndexes: Set<Int> = emptySet(),
) {
    // У крошки-ссылки и у всех правее неё путь не реальный — в меню «Перейти к реальному пути»
    fun isBelowLink(index: Int): Boolean {
        val firstLinkIndex = linkIndexes.minOrNull() ?: return false
        return index >= firstLinkIndex
    }
}

// Крошки цепочки пути: всё выше корня хранилища (navigationRootMap) — одной крошкой хранилища; linkPaths — какие папки
// цепочки символические ссылки
fun breadcrumbData(
    trailData: TrailData,
    navigationRootMap: Map<Path, NavigationRoot>,
    linkPaths: Set<Path>,
): BreadcrumbData {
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
    return BreadcrumbData(
        paths, nameProducers, selectedIndex, trailData.hasJump, root, canNavigateBack, linkIndexes,
        archiveIndexes,
    )
}
