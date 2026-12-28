/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.data.PasteMode
import me.zhanghai.android.files.filelist.data.PasteState
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.data.fileItemSetOf
import me.zhanghai.android.files.filelist.ui.FileListBottomBarAction
import me.zhanghai.android.files.filelist.ui.isFileSelectable
import me.zhanghai.android.files.filelist.ui.page.linkkontext.CopyPathPage
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.ARCHIVE
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.COPY
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.CREATE
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.CREATE_LINK
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.CUT
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.DELETE
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.EXTRACT
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.OPEN
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.SELECT_ALL
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction.SHARE
import me.zhanghai.android.files.settings.FileSortOptions
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Success
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FileListUiLogicTest {
    private val dir = linuxPath("/d")
    private val archiveDir = archivePath("/d/b.zip")
    private val files = listOf(directory("/d/sub"), file("/d/a"), file("/d/b"))
    private val error = IOException("boom")

    // Статусы списка

    @Test
    fun status_loadingWithoutFiles_showsLoading() {
        val content = FileListUiState.Content().withStatus(Loading(null), false)

        assertTrue(content.isLoading)
        assertFalse(content.isRefreshing)
    }

    @Test
    fun status_searching_noIndicatorInList() {
        val searching = FileListUiState.Content().withStatus(Loading(emptyList()), true)
        val restarted = FileListUiState.Content().withStatus(Loading(files), true, isRefreshShown = true)

        assertTrue(!searching.isRefreshing && !searching.isLoading && !searching.isEmpty)
        assertTrue(!restarted.isRefreshing && !restarted.isLoading)
    }

    @Test
    fun refreshOverlay_onlyOverReadyFolderList() {
        val folder = FileListUiState.Content().withStatus(Success(files), false)
        val loading = FileListUiState.Content().withStatus(Loading(null), false)
        val search = FileListUiState.Content(isSearch = true).withStatus(Success(files), true)

        assertTrue(folder.withRefreshOverlay(true).isRefreshing)
        assertFalse(folder.withRefreshOverlay(true).withRefreshOverlay(false).isRefreshing)
        assertFalse(loading.withRefreshOverlay(true).isRefreshing)
        assertFalse(search.withRefreshOverlay(true).isRefreshing)
    }

    @Test
    fun status_rereading_refreshOnlyWhenShown() {
        val rereading = FileListUiState.Content().withStatus(Loading(files), false)
        val rereadingShown = FileListUiState.Content().withStatus(Loading(files), false, isRefreshShown = true)

        assertTrue(!rereading.isRefreshing && !rereading.isLoading)
        assertTrue(rereadingShown.isRefreshing && !rereadingShown.isLoading)
    }

    @Test
    fun status_emptyFolderRereading_staysEmptyWithoutLoading() {
        val rereading = FileListUiState.Content().withStatus(Loading(emptyList()), false, isRefreshShown = true)

        assertTrue(rereading.isEmpty && rereading.isRefreshing && !rereading.isLoading)
    }

    @Test
    fun status_refreshShown_showsRefreshAfterLoad() {
        val loaded = FileListUiState.Content().withStatus(Success(files), false, isRefreshShown = true)
        val empty = FileListUiState.Content().withStatus(Success(emptyList()), false, isRefreshShown = true)
        val loadingFromScratch = FileListUiState.Content().withStatus(Loading(null), false, isRefreshShown = true)

        assertTrue(loaded.isRefreshing)
        assertTrue(empty.isRefreshing && empty.isEmpty)
        assertTrue(loadingFromScratch.isLoading && !loadingFromScratch.isRefreshing)
    }

    @Test
    fun status_successWithoutFiles_isEmpty() {
        assertTrue(FileListUiState.Content().withStatus(Success(emptyList()), false).isEmpty)
        assertFalse(FileListUiState.Content().withStatus(Success(files), false).isEmpty)
    }

    @Test
    fun status_error_onScreenOnlyWithoutFiles() {
        val withoutFiles = FileListUiState.Content().withStatus(Failure(null, error), false)
        val withFiles = FileListUiState.Content().withStatus(Failure(files, error), false)

        assertEquals(error, withoutFiles.error)
        assertNull(withFiles.error)
    }

    @Test
    fun status_errorOverEmptyFolder_staysEmpty() {
        // Прежний список пуст: «Нет файлов» и отметка на островке, а не ошибка вместо списка
        val failed = FileListUiState.Content().withStatus(Failure(emptyList(), error), false)

        assertNull(failed.error)
        assertTrue(failed.isEmpty)
    }

    @Test
    fun status_searchError_onScreenWhenNothingFound() {
        val nothingFound = FileListUiState.Content().withStatus(Failure(emptyList(), error), true)
        val found = FileListUiState.Content().withStatus(Failure(files, error), true)

        assertEquals(error, nothingFound.error)
        assertFalse(nothingFound.isEmpty)
        assertNull(found.error)
    }

    @Test
    fun status_retryAfterError_keepsErrorUntilAnswer() {
        val failed = FileListUiState.Content().withStatus(Failure(null, error), false)

        val retrying = failed.withStatus(Loading(null), false, isRefreshShown = true, isRereading = true)
        val loaded = retrying.withStatus(Success(files), false)
        val secondError = IOException("again")
        val failedAgain = retrying.withStatus(Failure(null, secondError), false)

        assertEquals(error, retrying.error)
        assertTrue(!retrying.isLoading && retrying.isRefreshing)
        assertTrue(loaded.error == null && !loaded.isLoading)
        assertEquals(secondError, failedAgain.error)
    }

    @Test
    fun status_searchRetryAfterError_keepsErrorUntilFound() {
        val failed = FileListUiState.Content().withStatus(Failure(emptyList(), error), true)

        val retrying = failed.withStatus(Loading(emptyList()), true, isRereading = true)
        val found = retrying.withStatus(Loading(files), true)
        val nothingFound = retrying.withStatus(Success(emptyList()), true)
        val otherQuery = failed.withStatus(Loading(emptyList()), true)

        assertEquals(error, retrying.error)
        assertTrue(!retrying.isLoading && !retrying.isRefreshing && !retrying.isEmpty)
        assertNull(found.error)
        assertTrue(nothingFound.error == null && nothingFound.isEmpty)
        assertNull(otherQuery.error)
    }

    @Test
    fun status_loadingFromScratch_withoutErrorOrRereading_showsLoading() {
        val failed = FileListUiState.Content().withStatus(Failure(null, error), false)

        // Другая папка после ошибки — не повтор: заготовки строк, ошибки нет
        val otherFolder = failed.withStatus(Loading(null), false)
        // Перечитывание без ошибки на экране (такого не бывает, но) — загрузка, а не пустой экран
        val rereadingWithoutError = FileListUiState.Content().withStatus(Loading(null), false, isRereading = true)

        assertTrue(otherFolder.isLoading && otherFolder.error == null)
        assertTrue(rereadingWithoutError.isLoading)
    }

    @Test
    fun status_keepsOtherFields() {
        val content = FileListUiState.Content(viewType = FileViewType.GRID, isLoading = true)

        val updated = content.withStatus(Success(files), false)

        assertEquals(FileViewType.GRID, updated.viewType)
        assertFalse(updated.isLoading)
    }

    // Фильтр результатов поиска (файлы папки — FolderSorterTest)

    @Test
    fun filterSearch_keepsFoundOrder() {
        val found = listOf(file("/d/b"), file("/d/x/.h", isHidden = true), directory("/d/z"), file("/d/a"))

        val result = filterSearchFiles(found, false, dir, false)

        assertEquals(listOf("b", "z", "a"), result.map { it.name })
    }

    @Test
    fun filterSearch_directoriesFirst_keepsFoundOrderInsideGroups() {
        val found = listOf(file("/d/b"), directory("/d/y"), file("/d/a"), directory("/d/x"))

        val result = filterSearchFiles(found, true, dir, true)

        assertEquals(listOf("y", "x", "b", "a"), result.map { it.name })
    }

    @Test
    fun filterSearch_hidesContentsOfHiddenDirectories() {
        val found = listOf(
            directory("/d/.git", isHidden = true),
            file("/d/.git/config"),
            file("/d/sub/.cache/c"),
            file("/d/sub/a"),
        )

        val hidden = filterSearchFiles(found, false, dir, false)
        val shown = filterSearchFiles(found, true, dir, false)

        assertEquals(listOf("a"), hidden.map { it.name })
        assertEquals(4, shown.size)
    }

    @Test
    fun isFileHidden_countsDirectoriesBelowSearchDirectoryOnly() {
        val inside = file("/.h/d/sub/a")

        assertFalse(isFileHidden(inside, linuxPath("/.h/d")))
        assertTrue(isFileHidden(file("/d/.h/a"), dir))
        assertFalse(isFileHidden(file("/d/.h/a"), null)) // вне поиска — только своё имя
        assertFalse(isFileHidden(fileItem(archivePath("/d/b.zip", ".h/a")), archiveDir)) // в архивах скрытых нет
    }

    // «Только для этой папки» после изменений

    @Test
    fun viewSortDefaultsToRestore_returnsDefaultsFromPanelOpening() {
        val opened = ViewSortDefaults(FileViewType.LIST, FileSortOptions(By.NAME, Order.ASCENDING, true))
        val changed = ViewSortDefaults(FileViewType.GRID, FileSortOptions(By.SIZE, Order.DESCENDING, true))
        val opening = ViewSortOpening(dir, opened)

        assertEquals(opened, viewSortDefaultsToRestore(opening, dir, changed))
        assertNull(viewSortDefaultsToRestore(opening, dir, opened)) // не меняли
        assertNull(viewSortDefaultsToRestore(opening, linuxPath("/e"), changed)) // открывали в другой папке
        assertNull(viewSortDefaultsToRestore(null, dir, changed)) // панель не открывали
    }

    // Панель выделения

    @Test
    fun selectionBar_files() {
        val actions = selectionBarActions(listOf(file("/d/a"), file("/d/b")), null, dir)

        assertEquals(listOf(CUT, COPY, DELETE, SELECT_ALL, ARCHIVE, CREATE_LINK, SHARE), actions)
    }

    // Папку не отправить: ни сама папка, ни ссылка на неё
    @Test
    fun selectionBar_directory_noShare() {
        val withDirectory = selectionBarActions(listOf(file("/d/a"), directory("/d/sub")), null, dir)
        val withLinkToDirectory =
            selectionBarActions(listOf(file("/d/a"), link("/d/link", "sub", isTargetDirectory = true)), null, dir)

        assertEquals(listOf(CUT, COPY, DELETE, SELECT_ALL, ARCHIVE, CREATE_LINK), withDirectory)
        assertFalse(SHARE in withLinkToDirectory)
    }

    @Test
    fun selectionBar_archiveFiles_canExtract() {
        val zips = listOf(file("/d/a.zip", mimeType = ZIP), file("/d/b.zip", mimeType = ZIP))
        val mixed = listOf(file("/d/a.zip", mimeType = ZIP), file("/d/a"))

        assertEquals(
            listOf(CUT, COPY, DELETE, SELECT_ALL, ARCHIVE, EXTRACT, CREATE_LINK, SHARE),
            selectionBarActions(zips, null, dir),
        )
        assertFalse(EXTRACT in selectionBarActions(mixed, null, dir))
    }

    // В архиве ссылку не создать — «Создать ссылку» нет; копирование — «Копировать», «Извлечь» — только распаковка
    @Test
    fun selectionBar_insideArchive_readOnly() {
        val entries = listOf(fileItem(archivePath("/d/b.zip", "x")), fileItem(archivePath("/d/b.zip", "y")))

        val actions = selectionBarActions(entries, null, archiveDir)

        assertEquals(listOf(COPY, SELECT_ALL, SHARE), actions)
    }

    @Test
    fun selectionBar_brokenLink_noShare() {
        val actions = selectionBarActions(listOf(file("/d/a"), brokenLink("/d/link")), null, dir)

        assertEquals(listOf(CUT, COPY, DELETE, SELECT_ALL, ARCHIVE, CREATE_LINK), actions)
    }

    @Test
    fun brokenLink_notSelectableForOpen_selectableForCreate() {
        val link = brokenLink("/d/link")

        assertFalse(isFileSelectable(link, pickOptions(PickOptions.Mode.OPEN_FILE)))
        assertTrue(isFileSelectable(link, pickOptions(PickOptions.Mode.CREATE_FILE)))
        assertTrue(isFileSelectable(file("/d/a"), pickOptions(PickOptions.Mode.OPEN_FILE)))
    }

    // «Перейти к цели» ссылки

    @Test
    fun linkToDirectory_opensTarget() {
        val navigation = symbolicLinkNavigation(link("/d/test/link", "../other/a/b/dir", isTargetDirectory = true))

        assertEquals(SymbolicLinkNavigation(linuxPath("/d/other/a/b/dir"), null), navigation)
    }

    @Test
    fun linkToFile_opensParentAndRevealsFile() {
        val relative = symbolicLinkNavigation(link("/d/test/link", "target.txt"))
        val absolute = symbolicLinkNavigation(link("/d/test/link", "/e/photos/picture.png"))

        assertEquals(SymbolicLinkNavigation(linuxPath("/d/test"), linuxPath("/d/test/target.txt")), relative)
        assertEquals(SymbolicLinkNavigation(linuxPath("/e/photos"), linuxPath("/e/photos/picture.png")), absolute)
    }

    // «Копировать путь» элемента: выбор только у рабочей ссылки

    @Test
    fun copyPath_fileOrBrokenLink_copiesAtOnce() {
        assertNull(copyPathPage(file("/d/test/a.txt")))
        assertNull(copyPathPage(brokenLink("/d/test/link")))
    }

    @Test
    fun copyPath_workingLink_asksLinkOrTarget() {
        val page = copyPathPage(link("/d/test/link", "../other/dir", isTargetDirectory = true))

        assertEquals(CopyPathPage(linuxPath("/d/test/link"), linuxPath("/d/other/dir")), page)
    }

    @Test
    fun brokenLink_noNavigation() {
        assertNull(symbolicLinkNavigation(brokenLink("/d/link")))
    }

    // Без доступа к цели: перейти можно (папка цели, цель подсвечена), выбор «путь ссылки / путь цели» есть; открыть,
    // отправить и выбрать для другого приложения — нет
    @Test
    fun accessDeniedLink_navigableButNotOpenable() {
        val link = accessDeniedLink("/d/link", "/data/x/secret.txt")

        assertEquals(
            SymbolicLinkNavigation(linuxPath("/data/x"), linuxPath("/data/x/secret.txt")),
            symbolicLinkNavigation(link),
        )
        assertEquals(CopyPathPage(linuxPath("/d/link"), linuxPath("/data/x/secret.txt")), copyPathPage(link))
        assertFalse(isFileSelectable(link, pickOptions(PickOptions.Mode.OPEN_FILE)))
        assertEquals(
            listOf(CUT, COPY, DELETE, SELECT_ALL, ARCHIVE, CREATE_LINK),
            selectionBarActions(listOf(file("/d/a"), link), null, dir),
        )
    }

    @Test
    fun selectionBar_pickModes() {
        val selected = listOf(file("/d/a"))

        assertEquals(listOf(OPEN), selectionBarActions(selected, pickOptions(PickOptions.Mode.OPEN_FILE), dir))
        assertEquals(
            listOf(OPEN, SELECT_ALL),
            selectionBarActions(selected, pickOptions(PickOptions.Mode.OPEN_FILE, allowMultiple = true), dir),
        )
        assertEquals(listOf(CREATE), selectionBarActions(selected, pickOptions(PickOptions.Mode.CREATE_FILE), dir))
    }

    @Test
    fun selectionBar_nothingSelected_onlySelectAll() {
        assertEquals(listOf(SELECT_ALL), selectionBarActions(emptyList(), null, dir))
        assertEquals(listOf(SELECT_ALL), selectionBarActions(emptyList(), null, archiveDir))
    }

    // Выбор для другого приложения: островок виден и без отметок, «Выбрать» — неактивная
    @Test
    fun selectionBar_nothingSelected_pick_openDisabledInIsland() {
        assertEquals(listOf(OPEN), selectionBarActions(emptyList(), pickOptions(PickOptions.Mode.OPEN_FILE), dir))
        assertEquals(
            listOf(OPEN, SELECT_ALL),
            selectionBarActions(emptyList(), pickOptions(PickOptions.Mode.OPEN_FILE, allowMultiple = true), dir),
        )
    }

    // Подпись островка выделения

    @Test
    fun selectionCounts_directoriesAndFiles() {
        assertEquals(SelectionCounts(1, 2, 0), selectionCounts(files))
        assertEquals(SelectionCounts(), selectionCounts(emptyList()))
    }

    // Пути для операции над выделенными

    @Test
    fun pathsWithoutNested_dropsPathsInsideSelectedDirectory() {
        val selected = listOf(
            directory("/d/sub"),
            file("/d/sub/a"),
            file("/d/sub/deep/b"),
            file("/d/a"),
            directory("/d/subway"), // не внутри /d/sub: сравниваются части пути, а не строки
        )

        assertEquals(
            listOf(linuxPath("/d/sub"), linuxPath("/d/a"), linuxPath("/d/subway")),
            selected.pathsWithoutNested(),
        )
    }

    @Test
    fun pathsWithoutNested_keepsFilesWithoutSelectedParent() {
        val selected = listOf(file("/d/a"), file("/d/sub/a"), directory("/e"))

        assertEquals(listOf(linuxPath("/d/a"), linuxPath("/d/sub/a"), linuxPath("/e")), selected.pathsWithoutNested())
    }

    // Нижняя панель

    private fun pasteState(mode: PasteMode, vararg files: FileItem): PasteState =
        PasteState(mode, fileItemSetOf(*files))

    @Test
    fun bottomBar_nothingToPaste_hidden() {
        assertNull(fileListBottomBar(null, PasteState(), dir))
    }

    @Test
    fun bottomBar_copy() {
        val bar = fileListBottomBar(null, pasteState(PasteMode.COPY, file("/e/a"), file("/e/b")), dir)!!

        assertEquals(FileListUiState.BottomBarTitle.Paste(R.string.file_list_paste_copy_title, "a", 1), bar.title)
        assertEquals(FileListBottomBarAction.PASTE, bar.action)
        assertNull(bar.hintRes)
        assertTrue(bar.isVisible && bar.isActionEnabled)
    }

    @Test
    fun bottomBar_cut() {
        val bar = fileListBottomBar(null, pasteState(PasteMode.MOVE, file("/e/a")), dir)!!

        assertEquals(FileListUiState.BottomBarTitle.Paste(R.string.file_list_paste_move_title, "a", 0), bar.title)
        assertEquals(FileListBottomBarAction.PASTE, bar.action)
    }

    @Test
    fun bottomBar_copyFromArchive_extracts() {
        val bar = fileListBottomBar(null, pasteState(PasteMode.COPY, fileItem(archivePath("/e/b.zip", "x"))), dir)!!

        assertEquals(FileListUiState.BottomBarTitle.Paste(R.string.file_list_paste_extract_title, "x", 0), bar.title)
        assertEquals(FileListBottomBarAction.EXTRACT_HERE, bar.action)
    }

    @Test
    fun bottomBar_inArchive_pasteDisabled() {
        val bar = fileListBottomBar(null, pasteState(PasteMode.COPY, file("/e/a")), archiveDir)!!

        assertFalse(bar.isActionEnabled)
    }

    // «Ссылки: N»: в папке на локальной ФС — можно (папку пользователя проверит создание), в архиве — нет, с причиной
    @Test
    fun bottomBar_links() {
        val bar = fileListBottomBar(null, pasteState(PasteMode.LINK, file("/e/a"), file("/e/b")), dir)!!

        assertEquals(FileListUiState.BottomBarTitle.Paste(R.string.file_list_paste_link_title, "a", 1), bar.title)
        assertEquals(FileListBottomBarAction.CREATE_LINKS, bar.action)
        assertTrue(bar.isActionEnabled)
        assertNull(bar.hintRes)
    }

    @Test
    fun bottomBar_linksInArchive_disabledWithReason() {
        val bar = fileListBottomBar(null, pasteState(PasteMode.LINK, file("/e/a")), archiveDir)!!

        assertFalse(bar.isActionEnabled)
        assertEquals(R.string.file_list_paste_link_not_supported, bar.hintRes)
    }

    @Test
    fun bottomBar_pickModes() {
        val paste = pasteState(PasteMode.COPY, file("/e/a"))

        val create = fileListBottomBar(pickOptions(PickOptions.Mode.CREATE_FILE), paste, dir)!!
        val openDirectory = fileListBottomBar(pickOptions(PickOptions.Mode.OPEN_DIRECTORY), paste, dir)!!

        assertEquals(FileListUiState.BottomBarTitle.FileName, create.title)
        assertEquals(FileListBottomBarAction.CREATE, create.action)
        assertEquals(FileListUiState.BottomBarTitle.OpenDirectory(dir), openDirectory.title)
        assertEquals(FileListBottomBarAction.OPEN, openDirectory.action)
        assertNull(fileListBottomBar(pickOptions(PickOptions.Mode.OPEN_FILE), paste, dir))
    }

    // Выбор цели ссылки: в хранилище ссылки «Выбрать эту папку» активна, в чужом (архив) — нет, с причиной
    private fun linkTargetPickOptions(): PickOptions =
        PickOptions(PickOptions.Mode.OPEN_ANY, null, true, emptyList(), false, false, sameStorageAs = dir)

    @Test
    fun bottomBar_pickLinkTarget() {
        val pickOptions = linkTargetPickOptions()

        val here = fileListBottomBar(pickOptions, PasteState(), linuxPath("/e"))!!
        val inArchive = fileListBottomBar(pickOptions, PasteState(), archiveDir)!!

        assertEquals(FileListBottomBarAction.OPEN, here.action)
        assertTrue(here.isActionEnabled)
        assertNull(here.hintRes)
        assertFalse(inArchive.isActionEnabled)
        assertEquals(R.string.file_list_paste_link_other_storage, inArchive.hintRes)
    }

    @Test
    fun pickLinkTarget_fileOrDirectoryOnSameStorage() {
        val pickOptions = linkTargetPickOptions()

        assertTrue(isFileSelectable(file("/e/a"), pickOptions))
        assertTrue(isFileSelectable(directory("/e/b"), pickOptions))
        assertFalse(isFileSelectable(fileItem(archivePath("/e/b.zip", "x")), pickOptions))
    }

    // Шаг «Ссылка» в «+»

    @Test
    fun createLinksIn_byStorage() {
        assertTrue(canCreateSymbolicLinksIn(dir))
        assertFalse(canCreateSymbolicLinksIn(archiveDir))
    }

    @Test
    fun linkTargetName_fromInput() {
        assertEquals("a.txt", symbolicLinkTargetName(linuxPath("/d"), "/e/a.txt"))
        assertEquals("a.txt", symbolicLinkTargetName(linuxPath("/d"), "../e/a.txt"))
        assertEquals("d", symbolicLinkTargetName(linuxPath("/d/sub"), ".."))
        assertEquals("", symbolicLinkTargetName(linuxPath("/d"), "/"))
        assertEquals("", symbolicLinkTargetName(linuxPath("/d"), " "))
    }

    // Имя следует за целью, пока его не правили руками
    @Test
    fun linkName_followsTargetUntilEdited() {
        assertEquals("b.txt", followSymbolicLinkName("", "", "b.txt"))
        assertEquals("b.txt", followSymbolicLinkName("a.txt", "a.txt", "b.txt"))
        assertEquals("mine", followSymbolicLinkName("mine", "a.txt", "b.txt"))
        assertEquals("", followSymbolicLinkName("", "a.txt", "b.txt")) // стёрли руками
    }
}
