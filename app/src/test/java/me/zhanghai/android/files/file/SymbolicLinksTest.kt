/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.filelist.linuxPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun linksByStorageType() {
        assertTrue(linuxPath("/storage/emulated/0/Download").supportsSymbolicLinks) // папку проверит создание
        assertFalse(archivePath("/d/a.zip", "x").supportsSymbolicLinks)
    }

    @Test
    fun relativizeNewLinkTarget() {
        val directory = linuxPath("/data/test")

        assertEquals("target.txt", directory.relativizeSymbolicLinkTarget(linuxPath("/data/test/target.txt")))
        assertEquals("../media/photos/a.png", directory.relativizeSymbolicLinkTarget(linuxPath("/data/media/photos/a.png")))
        assertEquals(".", directory.relativizeSymbolicLinkTarget(directory))
    }

    // Цель из поля «Цель»: абсолютная — как есть, относительная — от папки ссылки, с «..»; пусто и NUL — нет цели
    @Test
    fun targetInput_parsed() {
        val directory = linuxPath("/data/test")

        assertEquals(linuxPath("/storage/x.png"), directory.parseSymbolicLinkTargetInput("/storage/x.png"))
        assertEquals(linuxPath("/data/test/a/b"), directory.parseSymbolicLinkTargetInput("a/b/"))
        assertEquals(linuxPath("/data/media/a"), directory.parseSymbolicLinkTargetInput("../media/./a"))
        assertNull(directory.parseSymbolicLinkTargetInput(""))
        assertNull(directory.parseSymbolicLinkTargetInput("  "))
        assertNull(directory.parseSymbolicLinkTargetInput("a\u0000b"))
    }

    @Test
    fun absoluteTarget_keptAsIs() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("/storage/emulated/0/x.png")

        assertEquals(linuxPath("/storage/emulated/0/x.png"), target)
    }
}