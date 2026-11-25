/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListDialog
import me.zhanghai.android.files.filelist.FileListPermissionDialog
import me.zhanghai.android.files.filelist.FileListViewModel
import me.zhanghai.android.files.filelist.data.fileItemSetOf
import me.zhanghai.android.files.navigation.NavigationItem
import me.zhanghai.android.files.navigation.NavigationItemListLiveData
import me.zhanghai.android.files.util.valueCompat

// Главный экран целиком: «Назад», панель мест, FileListScreen, диалоги. Состояния элементов
// Compose (прокрутка, поле имени) и отступы под системные панели хранит FileListActivity
@Composable
internal fun FileListRoot(
    viewModel: FileListViewModel,
    windowInsets: Insets, // px, системные панели
    imeInset: Int, // px, клавиатура снизу окна вместе с панелью навигации; только панелям с полем ввода
    gridState: LazyGridState,
    createFileName: TextFieldState,
    isCreateFileNameFocusRequested: Boolean,
    onCreateFileNameFocused: () -> Unit,
    navigationListener: NavigationItem.Listener,
    onTitleChange: (String) -> Unit,
    onNavigationOpenChange: (Boolean) -> Unit,
    onOpenInNewTask: (Path) -> Unit,
    onPermissionDialogResult: (FileListPermissionDialog, shouldRequest: Boolean) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle() // только пока экран виден: иначе папка перечитывается в фоне
    val breadcrumbData = viewModel.breadcrumbLiveData.observeAsState().value

    val title = fileListTitle(state.topBar.pickOptions)
    LaunchedEffect(title) { onTitleChange(title) }

    // Порядок как у колбэков фрагмента: добавленный позже срабатывает первым. Условия — только
    // через enabled: BackHandler, появившийся в композиции позже, встал бы в начало очереди
    FileListExitConfirmation(
        enabled = state.topBar.pickOptions == null,
        windowInsets = windowInsets,
    )
    BackHandler(enabled = breadcrumbData != null && breadcrumbData.selectedIndex > 0) { viewModel.navigateUp() }
    BackHandler(enabled = state.topBar.isSearchExpanded) { viewModel.collapseSearch() }
    // Постоянный режим выбора (несколько файлов для другого приложения) «Назад» не закрывает: обычный «Назад», отметки
    // остаются
    BackHandler(enabled = state.selectionBar.isVisible && !state.selectionBar.isPersistent) {
        viewModel.stopSelectionMode()
    }
    // Нижнюю панель мест «Назад» закрывает сама: у неё своё окно

    // «Вид и сортировка»: один флаг на нижнюю панель и popover — при смене ширины окна панель переезжает
    var isViewSortOpen by rememberSaveable { mutableStateOf(false) }
    val isWide = LocalConfiguration.current.isPersistentNavigation
    // Панель создания: шаг и поля — здесь, чтобы пережить поворот и переезд между нижней панелью и окном по центру
    var createStep by rememberSaveable { mutableStateOf<FileListCreateStep?>(null) }
    val createName = rememberTextFieldState()
    val createLink = rememberFileListCreateLinkInput()
    val currentPath = viewModel.currentPathLiveData.observeAsState().value

    // В режиме выбора FAB скрыта: переход снял бы отметки. В постоянном режиме (несколько файлов для другого
    // приложения) отметки при переходе остаются — FAB видна, над островком
    val isFabVisible = !isWide &&
        !state.topBar.isSearchExpanded &&
        (!state.selectionBar.isVisible || state.selectionBar.isPersistent)
    val fabIslandPadding = if (state.selectionBar.isPersistent) {
        SELECTION_ISLAND_HEIGHT + dimensionResource(R.dimen.screen_edge_margin)
    } else {
        0.dp
    }

    FileListNavigation(
        isOpen = state.isNavigationOpen,
        windowInsets = windowInsets,
        items = NavigationItemListLiveData.observeAsState(NavigationItemListLiveData.valueCompat).value,
        currentPath = currentPath,
        listener = navigationListener,
        onOpenChange = onNavigationOpenChange,
    ) { screenInsets ->
        FileListScreen(
            windowInsets = screenInsets,
            imeInset = imeInset,
            isBottomBarVisible = state.bottomBar.isVisible,
            topBar = {
                FileListTopBar(
                    state = state.topBar,
                    onSearchExpand = { viewModel.expandSearch() },
                    onSearchCollapse = { viewModel.collapseSearch() },
                    onSearchQueryChange = { viewModel.onSearchQueryChange(it) },
                    onSearchSubmit = { viewModel.onSearchSubmit(it) },
                    isViewSortOpen = isViewSortOpen,
                    onViewSortOpenChange = { isViewSortOpen = it },
                    onCreate = {
                        createName.clearText()
                        createLink.clear()
                        viewModel.clearCreateLink()
                        createStep = it
                    },
                    onAction = { viewModel.onTopBarAction(it) },
                )
            },
            breadcrumbs = {
                FileListBreadcrumbs(
                    data = breadcrumbData,
                    onNavigate = { viewModel.navigateTo(it) },
                    onCopyPath = { viewModel.copyPathToClipboard(it) },
                    onOpenInNewTask = onOpenInNewTask,
                )
            },
            content = { bottomInset ->
                FileListContent(
                    state = state.content,
                    gridState = gridState,
                    listener = viewModel,
                    bottomInset = bottomInset,
                    onRefresh = { viewModel.refresh() },
                )
            },
            bottomBar = {
                FileListBottomBar(
                    state = state.bottomBar,
                    fileName = createFileName,
                    isFileNameFocusRequested = isCreateFileNameFocusRequested,
                    onFileNameFocused = onCreateFileNameFocused,
                    onClose = { viewModel.onBottomBarClose() },
                    onAction = { viewModel.onBottomBarAction(it, createFileName.text.toString()) },
                )
            },
            selectionIsland = { bottomPadding, startPadding, endPadding ->
                FileListSelectionIsland(
                    state = state.selectionBar,
                    bottomPadding = bottomPadding,
                    startPadding = startPadding,
                    endPadding = endPadding,
                    onAction = { viewModel.onSelectionAction(it) },
                )
            },
            fab = { bottomPadding, endPadding ->
                FileListFab(
                    visible = isFabVisible,
                    bottomPadding = bottomPadding + fabIslandPadding,
                    endPadding = endPadding,
                    onClick = { onNavigationOpenChange(true) },
                )
            },
        )
    }

    // После остальных BackHandler: «Назад» закрывает панель первой
    FileListViewSortSheet(
        visible = isViewSortOpen && !isWide,
        state = state.topBar,
        windowInsets = windowInsets,
        onAction = { viewModel.onTopBarAction(it) },
        onDismissRequest = { isViewSortOpen = false },
    )
    FileListCreatePanel(
        step = createStep,
        name = createName,
        link = createLink,
        linkState = state.createLink,
        directory = currentPath,
        // Панель растёт вверх над клавиатурой, экран под ней стоит
        windowInsets = Insets.of(
            windowInsets.left, windowInsets.top, windowInsets.right, maxOf(windowInsets.bottom, imeInset),
        ),
        onStepChange = { createStep = it },
        onCreate = { name, isDirectory -> viewModel.onCreateOk(name, isDirectory) },
        checkLinkName = { viewModel.checkSymbolicLinkName(it) },
        onCreateLink = { target, name, isRelative -> viewModel.onCreateLinkOk(target, name, isRelative) },
        onClearLinkState = { viewModel.clearCreateLink() },
    )
    FileListCreateLinkModal(
        dialog = state.dialog as? FileListDialog.CreateSymbolicLinks,
        // Поле имени: панель растёт вверх над клавиатурой, как панель создания
        windowInsets = Insets.of(
            windowInsets.left, windowInsets.top, windowInsets.right, maxOf(windowInsets.bottom, imeInset),
        ),
        checkName = { viewModel.checkSymbolicLinkName(it) },
        onCreate = { name, isRelative -> viewModel.onCreateSymbolicLinksOk(name, isRelative) },
        onDismissRequest = { viewModel.dismissDialog() },
    )
    FileListCopyPathModal(
        dialog = state.dialog as? FileListDialog.CopyPath,
        windowInsets = windowInsets,
        onCopy = {
            viewModel.dismissDialog()
            viewModel.copyPathToClipboard(it)
        },
        onDismissRequest = { viewModel.dismissDialog() },
    )
    FileListBrokenLinkModal(
        file = (state.dialog as? FileListDialog.BrokenSymbolicLink)?.file,
        windowInsets = windowInsets,
        onDelete = {
            viewModel.dismissDialog()
            viewModel.deleteFiles(fileItemSetOf(it))
        },
        onDismissRequest = { viewModel.dismissDialog() },
    )

    // Каждый в своём окне
    state.dialog?.let { FileListDialogHost(it, viewModel) }
    state.permissionDialog?.let { dialog ->
        FileListPermissionDialogHost(dialog) { onPermissionDialogResult(dialog, it) }
    }
}
