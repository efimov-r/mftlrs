/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java8.nio.file.Path
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.isListable
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filejob.UploadCopies
import me.zhanghai.android.files.filelist.FileListViewModel
import me.zhanghai.android.files.navigation.NavigationItem
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsContextMenuHost
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.page.MftlrsRootPageContainer
import me.zhanghai.android.files.ui.page.isMftlrsWideWindow
import me.zhanghai.android.files.ui.page.rememberMftlrsPageAnchor
import me.zhanghai.android.files.util.valueCompat

// Экран для страниц окон главного экрана (filelist/ui/page/): не через viewModel() — у записи стека своё хранилище
// ViewModel, в нём был бы новый FileListViewModel. Колбэки в поля страницы не положить: она Parcelable
internal val LocalFileListViewModel = staticCompositionLocalOf<FileListViewModel> {
    error("LocalFileListViewModel не задан: страница вне FileListRoot")
}

private const val ISLAND_SETTLE_MILLIS = 100L // высота островка не менялась столько — анимация кончилась

// Действия пунктов мест (NavigationPage): их выполняет FileListActivity
internal val LocalNavigationItemListener = staticCompositionLocalOf<NavigationItem.Listener> {
    error("LocalNavigationItemListener не задан: страница вне FileListRoot")
}

// Главный экран целиком: «Назад», панель мест, FileListScreen, окна (стеки страниц FileListViewModel), диалоги.
// Состояния элементов Compose (прокрутка, поле имени) и отступы под системные панели хранит FileListActivity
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
    openWait: FileListOpenWait, // файл открывается в другом окне — затемнение поверх всего (FileListOpenWaitLayer)
) {
    // Значки строк — общие на экран; другая плотность или конфигурация — заново: Painter помнит размер и тему
    val iconPainters = remember(LocalDensity.current, LocalConfiguration.current) { FileIconPainters() }
    CompositionLocalProvider(
        LocalFileListViewModel provides viewModel,
        LocalNavigationItemListener provides navigationListener,
        LocalFileIconPainters provides iconPainters,
    ) {
        // Фон экрана и цвет текста на нём (onBackground): без Surface Text без цвета — чёрный и в тёмной теме
        Surface(color = MaterialTheme.colorScheme.background) {
            FileListRootContent(
                viewModel = viewModel,
                windowInsets = windowInsets,
                imeInset = imeInset,
                gridState = gridState,
                createFileName = createFileName,
                isCreateFileNameFocusRequested = isCreateFileNameFocusRequested,
                onCreateFileNameFocused = onCreateFileNameFocused,
                onTitleChange = onTitleChange,
                onNavigationOpenChange = onNavigationOpenChange,
                onOpenInNewTask = onOpenInNewTask,
            )
            FileListOpenWaitLayer(openWait) // последним: поверх экрана и окон-панелей, «Назад» — ему первому
        }
    }
}

@Composable
private fun FileListRootContent(
    viewModel: FileListViewModel,
    windowInsets: Insets,
    imeInset: Int,
    gridState: LazyGridState,
    createFileName: TextFieldState,
    isCreateFileNameFocusRequested: Boolean,
    onCreateFileNameFocused: () -> Unit,
    onTitleChange: (String) -> Unit,
    onNavigationOpenChange: (Boolean) -> Unit,
    onOpenInNewTask: (Path) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle() // только пока экран виден: иначе папка перечитывается в фоне
    // На экране крошки и поле поиска — вместе со списком (state); «Назад» — по настоящему пути и полю: переход уже сделан,
    // хотя список ещё прежний. Пока списка на экране не было (запуск) — крошки настоящего пути: прежнего списка нет, а
    // заголовок без них — «Файлы»
    val backBreadcrumbData = viewModel.breadcrumbLiveData.observeAsState().value
    val breadcrumbData = state.breadcrumbs ?: backBreadcrumbData
    val isSearchOpen by viewModel.searchViewExpandedLiveData.observeAsState(false)

    val title = fileListTitle(state.topBar.pickOptions)
    LaunchedEffect(title) { onTitleChange(title) }

    // Порядок как у колбэков фрагмента: добавленный позже срабатывает первым. Условия — только
    // через enabled: BackHandler, появившийся в композиции позже, встал бы в начало очереди
    // Только в своих окнах (значок, новое окно, ярлык); окно другого приложения и выбор — «Назад» системе
    FileListExitConfirmation(
        enabled = state.topBar.pickOptions == null && state.asksOnExit,
        stack = viewModel.windowStack,
    )
    // Вверх по крошкам или к прыжку («Перейти к…», цель ссылки, папка из поиска) — TrailData. Пришли в память из Root —
    // из её корня тоже вверх, крошки снова Root
    // Листание папок свайпом (настройка): сдвиг экрана при смене папки — FileListFolderTransition
    val isFolderSwipe by Settings.FILE_LIST_FOLDER_SWIPE.observeAsState(Settings.FILE_LIST_FOLDER_SWIPE.valueCompat)
    val folderTransition = rememberFolderTransitionState()
    if (BuildConfig.DEBUG) FileListScreenTrace(state, breadcrumbData, folderTransition) // журнал: что в кадре, рассинхрон
    // Переход со сдвигом — и экрану, и ViewModel: папка, которая читается с нуля, тогда на экране сразу (её загрузку
    // прячет сдвиг), а не после удержания прежнего списка
    BackHandler(enabled = backBreadcrumbData?.canNavigateBack == true) {
        if (isFolderSwipe) {
            folderTransition.expectShift(direction = -1)
            viewModel.expectAnimatedTransition()
        }
        viewModel.navigateBack()
    }
    // Открытие папки или архива из списка — короткий сдвиг вглубь; открылось не оно (файл, окно APK) — сдвига нет
    val fileItemListener: FileItemListener = remember(viewModel, folderTransition, isFolderSwipe) {
        if (!isFolderSwipe) {
            viewModel
        } else {
            object : FileItemListener by viewModel {
                override fun openFile(file: FileItem) {
                    if (file.isListable) {
                        folderTransition.expectShift(direction = 1)
                        viewModel.expectAnimatedTransition()
                    }
                    viewModel.openFile(file)
                }
            }
        }
    }
    BackHandler(enabled = isSearchOpen) { viewModel.collapseSearch() }
    // Постоянный режим выбора (несколько файлов для другого приложения) «Назад» не закрывает: обычный «Назад», отметки
    // остаются
    BackHandler(enabled = state.selectionBar.isVisible && !state.selectionBar.isPersistent) {
        viewModel.stopSelectionMode()
    }
    // Окна (и панель мест в узком окне) «Назад» закрывают сами: их BackHandler появляется позже

    val isWide = LocalConfiguration.current.isMftlrsWideWindow
    val viewSortAnchor = rememberMftlrsPageAnchor() // кнопка «Вид и сортировка»: окно в широком окне — у неё
    // Хранилище открытой папки — как первая крошка; не корень хранилища (сервер скрыт в местах) — её имя
    val context = LocalContext.current
    val storageName = breadcrumbData?.let { data ->
        data.root?.getName(context) ?: data.nameProducers.firstOrNull()?.invoke(context)
    }
    // Архив, внутри которого открытая папка (в архиве в архиве — внутренний): под заголовком вместо места. Крошки
    // правее текущей (после «Назад») не в счёт
    val archiveName = breadcrumbData?.let { data ->
        data.archiveIndexes.filter { it <= data.selectedIndex }.maxOrNull()?.let { data.nameProducers[it](context) }
    }

    // Метка «Shizuku» или «Root» — по крошкам: на сервере её нет
    val isInLocalMemory = remember(breadcrumbData) {
        breadcrumbData != null && breadcrumbData.paths[breadcrumbData.selectedIndex].isInLocalMemory
    }
    val isClosedFolderLabelShown = isInLocalMemory && state.closedFolderState.access != ClosedFolderAccess.ORDINARY

    // В режиме выбора FAB скрыта: переход снял бы отметки. В постоянном режиме (несколько файлов для другого
    // приложения) отметки при переходе остаются — FAB видна, над островком
    val isFabVisible = !isWide &&
        !state.topBar.isSearchExpanded &&
        (!state.selectionBar.isVisible || state.selectionBar.isPersistent)
    // Высота островка, пока он на экране: над ним FAB, под неё — конец списка. Меняется каждый кадр анимации, поэтому
    // здесь не читается: FAB — каждый кадр, список — когда высота устоялась (иначе список перемерялся бы всю анимацию)
    val islandSpace = remember { mutableStateOf(0.dp) }
    val settledIslandSpace = produceState(0.dp) {
        snapshotFlow { islandSpace.value }.collectLatest {
            delay(ISLAND_SETTLE_MILLIS)
            value = it
        }
    }

    // Папка из крошек — по крошке или кнопкой «Открыть “…”», когда текущей больше нет. Список в кэше — полный сдвиг, правее
    // текущей — справа; нет в кэше — прыжок
    val navigateToCrumb = { path: Path ->
        val index = breadcrumbData?.paths?.indexOf(path) ?: -1
        if (isFolderSwipe && breadcrumbData != null && index != -1 && index != breadcrumbData.selectedIndex &&
            viewModel.hasCachedFileList(path)) {
            val direction = if (index > breadcrumbData.selectedIndex) 1 else -1
            val outgoing = FolderTransitionOutgoing(state.content, gridState.scrollPosition)
            folderTransition.slide(direction, outgoing) {
                viewModel.expectAnimatedTransition()
                viewModel.navigateTo(path)
            }
        } else {
            viewModel.navigateTo(path)
        }
    }

    // Слой контекстного меню файла (долгое нажатие) — над экраном и постоянной панелью мест, под окнами
    MftlrsContextMenuHost(windowInsets = windowInsets, imeInset = imeInset) {
        FileListNavigation(
            stack = viewModel.navigationStack,
            windowInsets = windowInsets,
        ) { screenInsets ->
            FileListScreen(
                windowInsets = screenInsets,
                imeInset = imeInset,
                isBottomBarVisible = state.bottomBar.isVisible,
                topBar = {
                    FileListTopBar(
                        state = state.topBar,
                        storageName = storageName,
                        archiveName = archiveName,
                        onSearchExpand = { viewModel.expandSearch() },
                        onSearchCollapse = { viewModel.collapseSearch() },
                        onSearchQueryChange = { viewModel.onSearchQueryChange(it) },
                        onSearchSubmit = { viewModel.onSearchSubmit(it) },
                        viewSortAnchor = viewSortAnchor,
                        onViewSortOpen = { viewModel.openViewSort() },
                        onCreate = { viewModel.openCreate(directoryOnly = it) },
                        onAction = { viewModel.onTopBarAction(it) },
                    )
                },
                breadcrumbs = {
                    Row(modifier = Modifier.height(BREADCRUMBS_HEIGHT)) {
                        FileListBreadcrumbs(
                            data = breadcrumbData,
                            swipeTarget = { folderTransition.swipeTarget },
                            swipeProgress = { folderTransition.progress },
                            swipeArrival = { folderTransition.swipeArrival },
                            onSwipeArrivalShown = { folderTransition.consumeSwipeArrival() },
                            onNavigate = navigateToCrumb,
                            onCopyPath = { viewModel.copyPathToClipboard(it) },
                            onOpenInNewTask = onOpenInNewTask,
                            onShowProperties = { viewModel.showPropertiesDialog(it) },
                            onNavigateToRealPath = { viewModel.navigateToRealPath(it) },
                            modifier = Modifier.weight(1f),
                        )
                        if (isClosedFolderLabelShown) {
                            ClosedFolderLabel(state.closedFolderState, onClick = { viewModel.openClosedFolderPage() })
                        }
                    }
                },
                content = { bottomInset ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        FileListFolderTransition(
                            state = folderTransition,
                            content = state.content,
                            gridState = gridState,
                            isEnabled = isFolderSwipe,
                            // Свайпа нет в режиме выбора и в поиске (decisions.md)
                            isSwipeEnabled = !state.content.isSelectionMode && !state.topBar.isSearchExpanded,
                            swipeTarget = { direction ->
                                val data = breadcrumbData
                                val index = if (data != null) data.selectedIndex + direction else -1
                                if (data == null || index !in data.paths.indices) {
                                    null
                                } else {
                                    val path = data.paths[index]
                                    FolderSwipeTarget(path, viewModel.folderPreview(path))
                                }
                            },
                            onSwipeNavigate = {
                                viewModel.expectAnimatedTransition()
                                viewModel.navigateTo(it)
                            },
                        ) { content, listGridState, isOnScreen ->
                            FileListContent(
                                state = content,
                                gridState = listGridState,
                                listener = fileItemListener,
                                bottomInset = bottomInset,
                                isRefreshOnButton = state.topBar.isRefreshInTopBar || state.refreshFailure != null,
                                onRefresh = { viewModel.refresh() },
                                onRequestStorageAccess = { viewModel.requestAllFilesAccess() },
                                isScrollbarSuppressed = !folderTransition.isIdle,
                                isSkeletonFadeIn = !isOnScreen,
                                islandSpace = settledIslandSpace.value,
                                directoryName = { path ->
                                    val index = breadcrumbData?.paths?.indexOf(path) ?: -1
                                    breadcrumbData?.nameProducers?.getOrNull(index)?.invoke(context) ?: path.name
                                },
                                onOpenDirectory = navigateToCrumb,
                                onOpenServerForm = { viewModel.openServerForm() },
                            )
                        }
                        // Прежний список держится, пока читается новая папка (переход без сдвига): касания не доходят
                        // до него — второй тап открыл бы папку прежней
                        if (state.isListHeld) FileListTouchBlocker()
                    }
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
                island = { bottomPadding, startPadding, endPadding ->
                    FileListIsland(
                        selection = state.selectionBar,
                        refreshFailure = state.refreshFailure,
                        bottomPadding = bottomPadding,
                        startPadding = startPadding,
                        endPadding = endPadding,
                        onSelectionAction = { viewModel.onSelectionAction(it) },
                        onJobClose = { viewModel.onJobClose(it) },
                        onCopySend = { UploadCopies.sendAgain(it) },
                        onRetryRefresh = { viewModel.refresh() },
                        onStopRefresh = { viewModel.stopRefresh() },
                        onSpaceChange = { islandSpace.value = it },
                    )
                },
                fab = { bottomPadding, endPadding ->
                    // При выборе нескольких файлов для другого приложения островок есть всегда: до первого замера —
                    // его высота без операций, иначе FAB при открытии поднималась бы
                    val islandHeight = maxOf(
                        islandSpace.value,
                        if (state.selectionBar.isPersistent) SELECTION_ISLAND_HEIGHT else 0.dp,
                    )
                    val margin = dimensionResource(R.dimen.screen_edge_margin)
                    val fabIslandPadding by animateDpAsState(
                        targetValue = if (islandHeight > 0.dp) islandHeight + margin else 0.dp,
                        label = "fabIslandPadding",
                    )
                    FileListFab(
                        visible = isFabVisible,
                        bottomPadding = bottomPadding + fabIslandPadding,
                        endPadding = endPadding,
                        onClick = { onNavigationOpenChange(true) },
                    )
                },
            )
        }
    }

    // Окна — стеки страниц FileListViewModel; после остальных BackHandler: «Назад» закрывает окно первым. Панель снизу
    // растёт над клавиатурой, экран под ней стоит. Места: в узком окне — панель снизу (открывает FAB), в широком — окно
    // для страниц глубже корня (корень — в постоянной панели FileListNavigation)
    MftlrsRootPageContainer(
        stack = viewModel.navigationStack,
        isRootOpen = state.isNavigationOpen,
        onRootOpenChange = onNavigationOpenChange,
        windowInsets = windowInsets,
        imeInset = imeInset,
    )
    MftlrsPageContainer(viewModel.viewSortStack, windowInsets, imeInset, anchor = viewSortAnchor)
    MftlrsPageContainer(viewModel.windowStack, windowInsets, imeInset) // «+», вопросы, «Копировать путь» и др.
    // Последним: объяснение перед запросом разрешения — поверх другого окна, «Назад» сначала ему
    MftlrsPageContainer(viewModel.permissionStack, windowInsets, imeInset, isUnprompted = true)
}

// Слой поверх списка: забирает все касания, до списка они не доходят
@Composable
private fun BoxScope.FileListTouchBlocker() {
    Box(
        modifier = Modifier
            .matchParentSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
    )
}
