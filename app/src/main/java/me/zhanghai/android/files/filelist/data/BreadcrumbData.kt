/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import android.content.Context
import java8.nio.file.Path
import me.zhanghai.android.files.navigation.NavigationRoot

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
