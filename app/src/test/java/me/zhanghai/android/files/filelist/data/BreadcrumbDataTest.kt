/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import android.content.Context
import java8.nio.file.Path
import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.filelist.ui.ScrollPosition
import me.zhanghai.android.files.navigation.NavigationRoot
import me.zhanghai.android.files.provider.common.StorageSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BreadcrumbDataTest {
    private class TestRoot(override val path: Path) : NavigationRoot {
        override val iconRes: Int = 0
        override fun getName(context: Context): String = "root"
        override val hasSpace: Boolean = false
        override fun readSpace(): StorageSpace? = null
    }

    private fun BreadcrumbData.pathStrings(): List<String> = paths.map { it.toString() }

    @Test
    fun withoutRoots_crumbsAreTrail() {
        val data = breadcrumbData(TrailData.of(linuxPath("/a/b")), emptyMap(), emptySet())

        assertEquals(listOf("/", "/a", "/a/b"), data.pathStrings())
        assertEquals(2, data.selectedIndex)
        assertNull(data.root)
        assertTrue(data.canNavigateBack)
    }

    @Test
    fun storageRoot_replacesCrumbsAboveIt() {
        val root = TestRoot(linuxPath("/a"))

        val data = breadcrumbData(TrailData.of(linuxPath("/a/b/c")), mapOf(root.path to root), emptySet())

        assertEquals(listOf("/a", "/a/b", "/a/b/c"), data.pathStrings())
        assertEquals(2, data.selectedIndex)
        assertSame(root, data.root)
        assertTrue(data.canNavigateBack)
    }

    @Test
    fun atStorageRoot_cannotNavigateBack() {
        val root = TestRoot(linuxPath("/a"))

        val data = breadcrumbData(TrailData.of(linuxPath("/a")), mapOf(root.path to root), emptySet())

        assertEquals(listOf("/a"), data.pathStrings())
        assertEquals(0, data.selectedIndex)
        assertFalse(data.canNavigateBack)
    }

    @Test
    fun rootRightOfCurrent_isPlainCrumb() {
        val root = TestRoot(linuxPath("/a/b"))
        val trail = TrailData.of(linuxPath("/a/b/c")).navigateTo(ScrollPosition(0, 0), linuxPath("/a"))

        val data = breadcrumbData(trail, mapOf(root.path to root), emptySet())

        assertEquals(listOf("/", "/a", "/a/b", "/a/b/c"), data.pathStrings())
        assertEquals(1, data.selectedIndex)
        assertNull(data.root)
    }

    @Test
    fun linksAndArchives_areMarked() {
        val path = archivePath("/a/b.zip", "dir")
        val trail = TrailData.of(path)

        val data = breadcrumbData(trail, emptyMap(), setOf(linuxPath("/a")))

        assertEquals(setOf(1), data.linkIndexes)
        assertEquals(setOf(2), data.archiveIndexes)
        assertTrue(data.isBelowLink(3))
        assertFalse(data.isBelowLink(0))
    }
}
