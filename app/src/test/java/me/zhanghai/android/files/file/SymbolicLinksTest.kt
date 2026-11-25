/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.filelist.linuxPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SymbolicLinksTest {
    @Test
    fun relativeTarget_resolvedFromLinkDirectory() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("target.txt")

        assertEquals(linuxPath("/data/test/target.txt"), target)
    }

    @Test
    fun relativeTargetWithParent_normalized() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("../other/a/b/dir")

        assertEquals(linuxPath("/data/other/a/b/dir"), target)
    }

    @Test
    fun insideStorageVolume_noLinks() {
        val volumes = listOf(File("/storage/emulated/0"), File("/storage/1234-5678"))

        assertTrue(File("/storage/emulated/0/Download/a").isInsideAny(volumes))
        assertTrue(File("/storage/1234-5678").isInsideAny(volumes))
        assertFalse(File("/data/user/0/app/files").isInsideAny(volumes))
        assertFalse(File("/storage/emulated/01").isInsideAny(volumes)) // по компонентам пути, не по строке
    }

    @Test
    fun archive_noLinks() {
        assertFalse(archivePath("/d/a.zip", "x").supportsSymbolicLinks)
    }

    @Test
    fun absoluteTarget_keptAsIs() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("/storage/emulated/0/x.png")

        assertEquals(linuxPath("/storage/emulated/0/x.png"), target)
    }
}