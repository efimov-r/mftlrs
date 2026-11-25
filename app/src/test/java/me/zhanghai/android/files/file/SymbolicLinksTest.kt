/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import me.zhanghai.android.files.filelist.linuxPath
import org.junit.Assert.assertEquals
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
    fun absoluteTarget_keptAsIs() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("/storage/emulated/0/x.png")

        assertEquals(linuxPath("/storage/emulated/0/x.png"), target)
    }
}