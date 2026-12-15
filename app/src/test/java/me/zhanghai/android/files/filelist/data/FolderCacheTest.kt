/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import android.content.Context
import java8.nio.file.Path
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.navigation.NavigationRoot
import me.zhanghai.android.files.provider.common.StorageSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderCacheTest {
    @Test
    fun noCopy_isRead() {
        assertEquals(NeighborRead.ABSENT, neighborRead(hasCopy = false, isChanged = false, isWatched = false, 0))
    }

    @Test
    fun changedCopy_isRead_evenIfWatchedAndNew() {
        assertEquals(NeighborRead.CHANGED, neighborRead(hasCopy = true, isChanged = true, isWatched = true, 0))
    }

    @Test
    fun watchedCopy_isKept_howeverOld() {
        assertNull(neighborRead(hasCopy = true, isChanged = false, isWatched = true, ageMillis = 3_600_000))
    }

    @Test
    fun unwatchedCopy_isKeptWhileFresh() {
        assertNull(neighborRead(hasCopy = true, isChanged = false, isWatched = false, NEIGHBOR_FRESH_MILLIS))
    }

    @Test
    fun unwatchedCopy_isReadWhenOld() {
        assertEquals(
            NeighborRead.OLD,
            neighborRead(hasCopy = true, isChanged = false, isWatched = false, NEIGHBOR_FRESH_MILLIS + 1),
        )
    }

    @Test
    fun singleChange_isReadAfterQuiet() {
        assertEquals(1_000L + NEIGHBOR_CHANGE_QUIET_MILLIS, neighborChangeReadAt(1_000, 1_000))
    }

    @Test
    fun continuousChanges_areReadNoLaterThanMaxWait() {
        // Изменения каждую секунду: затишье не наступает — читаем не позже MAX_WAIT от первого
        assertEquals(NEIGHBOR_CHANGE_MAX_WAIT_MILLIS, neighborChangeReadAt(0, NEIGHBOR_CHANGE_MAX_WAIT_MILLIS - 500))
    }

    private fun crumbs(vararg paths: String, selectedIndex: Int): BreadcrumbData =
        BreadcrumbData(paths.map { linuxPath(it) }, paths.map { { _: Context -> "" } }, selectedIndex)

    private fun BreadcrumbData.neighborStrings(): List<String> = swipeNeighbors().map { it.toString() }

    @Test
    fun neighbors_leftAndRight() {
        assertEquals(listOf("/a", "/a/b/c"), crumbs("/a", "/a/b", "/a/b/c", selectedIndex = 1).neighborStrings())
    }

    @Test
    fun neighbors_deepest_onlyParent() {
        assertEquals(listOf("/a/b"), crumbs("/a", "/a/b", "/a/b/c", selectedIndex = 2).neighborStrings())
    }

    @Test
    fun neighbors_firstCrumb_onlyRight() {
        assertEquals(listOf("/a/b"), crumbs("/a", "/a/b", selectedIndex = 0).neighborStrings())
    }

    @Test
    fun neighbors_storageRoot_notAboveIt() {
        // Крошки начинаются с корня хранилища: выше него соседа нет, хотя цепочка пути длиннее
        val root = linuxPath("/a")
        val data = breadcrumbData(TrailData.of(linuxPath("/a/b")), mapOf(root to TestRoot(root)), emptySet())

        assertEquals(listOf("/a"), data.neighborStrings())
    }

    @Test
    fun neighbors_singleCrumb_none() {
        assertEquals(emptyList<String>(), crumbs("/a", selectedIndex = 0).neighborStrings())
    }

    private class TestRoot(override val path: Path) : NavigationRoot {
        override val iconRes: Int = 0
        override fun getName(context: Context): String = "root"
        override val hasSpace: Boolean = false
        override fun readSpace(): StorageSpace? = null
    }
}
