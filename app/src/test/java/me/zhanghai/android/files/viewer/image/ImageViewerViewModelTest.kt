/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import me.zhanghai.android.files.filelist.linuxPath
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageViewerViewModelTest {
    // Path — сам Iterable<Path>: «+» к набору падал на настоящем пути
    @Test
    fun deleted_wholePathsKept() {
        val viewModel = ImageViewerViewModel()
        viewModel.onDeleted(linuxPath("/s/a.png"))
        viewModel.onDeleted(linuxPath("/s/b.png"))
        assertEquals(setOf(linuxPath("/s/a.png"), linuxPath("/s/b.png")), viewModel.deletedPaths.value)
    }
}
