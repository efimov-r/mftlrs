/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import java8.nio.file.Path
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.settings.FileViewType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileListScreenSnapshotTest {
    private val folder = linuxPath("/storage/emulated/0/Download")
    private val other = linuxPath("/storage/emulated/0/Download/grid")

    @Test
    fun folderWithItsCrumb() {
        assertNull(snapshot(crumb = folder, list = folder).mismatch())
    }

    @Test
    fun folderUnderSearchFieldWithoutQuery() {
        assertNull(snapshot(crumb = folder, list = folder, isSearchBar = true).mismatch())
    }

    @Test
    fun searchResultsUnderSearchField() {
        assertNull(snapshot(crumb = folder, list = folder, isSearchBar = true, isSearchList = true).mismatch())
    }

    @Test
    fun searchResultsUnderNormalBar() {
        assertEquals(
            "результаты поиска под обычной панелью",
            snapshot(crumb = folder, list = folder, isSearchList = true).mismatch(),
        )
    }

    // «Назад» к результатам без свайпа: поле поиска и крошка папки поиска, под ними — ещё папка прыжка
    @Test
    fun previousFolderUnderNewCrumb() {
        assertEquals(
            "крошка и список — разные папки",
            snapshot(crumb = folder, list = other, isSearchBar = true).mismatch(),
        )
    }

    @Test
    fun slideShowsTwoFoldersOnPurpose() {
        assertNull(snapshot(crumb = other, list = folder, transition = FolderTransitionKind.SLIDE).mismatch())
        assertNull(snapshot(crumb = other, list = folder, transition = FolderTransitionKind.DRAG).mismatch())
    }

    @Test
    fun shiftIsAlreadyTheNewFolder() {
        assertEquals(
            "крошка и список — разные папки",
            snapshot(crumb = other, list = folder, transition = FolderTransitionKind.SHIFT).mismatch(),
        )
    }

    @Test
    fun noListYet() {
        assertNull(snapshot(crumb = folder, list = null).mismatch())
    }

    private fun snapshot(
        crumb: Path?,
        list: Path?,
        isSearchBar: Boolean = false,
        isSearchList: Boolean = false,
        transition: FolderTransitionKind? = null,
    ) = FileListScreenSnapshot(
        crumbPath = crumb,
        isSearchBar = isSearchBar,
        listDirectory = list,
        isSearchList = isSearchList,
        fileCount = 0,
        isLoading = false,
        isRefreshing = false,
        hasError = false,
        viewType = FileViewType.LIST,
        transition = transition,
        isTransitionHolding = false,
    )
}
