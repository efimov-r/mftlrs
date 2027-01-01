/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Parcelable
import android.os.SystemClock
import android.text.TextUtils
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asFlow
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.createDummyArchiveRoot
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isArchiveFile
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.isSymbolicLinkTargetAccessDenied
import me.zhanghai.android.files.file.isListable
import me.zhanghai.android.files.file.listablePath
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filejob.FileJobProgresses
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.data.BreadcrumbData
import me.zhanghai.android.files.filelist.data.BreadcrumbLiveData
import me.zhanghai.android.files.filelist.data.CreateArchiveType
import me.zhanghai.android.files.filelist.data.DirectoryCopy
import me.zhanghai.android.files.filelist.data.DirectoryNotFoundException
import me.zhanghai.android.files.filelist.data.DirectoryRead
import me.zhanghai.android.files.filelist.data.FileItemSet
import me.zhanghai.android.files.filelist.data.FileSortOptionsLiveData
import me.zhanghai.android.files.filelist.data.FileViewSortPathSpecificLiveData
import me.zhanghai.android.files.filelist.data.FileViewTypeLiveData
import me.zhanghai.android.files.filelist.data.FolderCache
import me.zhanghai.android.files.filelist.data.FolderSorter
import me.zhanghai.android.files.filelist.data.JumpSearch
import me.zhanghai.android.files.filelist.data.LastPickDirectories
import me.zhanghai.android.files.filelist.data.MissingPlace
import me.zhanghai.android.files.filelist.data.toPickStartOrNull
import me.zhanghai.android.files.filelist.data.PasteMode
import me.zhanghai.android.files.filelist.data.PasteState
import me.zhanghai.android.files.filelist.data.PathIsFileException
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.data.SearchRead
import me.zhanghai.android.files.filelist.data.SearchState
import me.zhanghai.android.files.filelist.data.TrailData
import me.zhanghai.android.files.filelist.data.TrailLiveData
import me.zhanghai.android.files.filelist.data.breadcrumbData
import me.zhanghai.android.files.filelist.data.directoryFiles
import me.zhanghai.android.files.filelist.data.fileItemSetOf
import me.zhanghai.android.files.filelist.data.searchFiles
import me.zhanghai.android.files.filelist.data.swipeNeighbors
import me.zhanghai.android.files.filelist.ui.FileItemListener
import me.zhanghai.android.files.filelist.ui.FileListBottomBarAction
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction
import me.zhanghai.android.files.filelist.ui.FileListTopBarAction
import me.zhanghai.android.files.filelist.ui.FolderTransitionOutgoing
import me.zhanghai.android.files.filelist.ui.ScrollPosition
import me.zhanghai.android.files.filelist.ui.isFileSelectable
import me.zhanghai.android.files.filelist.ui.page.linkkontext.BrokenLinkPage
import me.zhanghai.android.files.filelist.ui.page.linkkontext.LinkAccessDeniedPage
import me.zhanghai.android.files.filelist.ui.page.linkkontext.CreateLinksPage
import me.zhanghai.android.files.filelist.ui.page.crate.CreateNamePage
import me.zhanghai.android.files.filelist.ui.page.crate.CreatePage
import me.zhanghai.android.files.filelist.ui.page.ArchiveNameEncodingPage
import me.zhanghai.android.files.filelist.ui.page.ClosedFolderPage
import me.zhanghai.android.files.filelist.ui.page.CreateArchivePage
import me.zhanghai.android.files.filelist.ui.page.DeletePage
import me.zhanghai.android.files.filelist.ui.page.DeleteUnsentCopyPage
import me.zhanghai.android.files.filelist.ui.page.NavigateToPage
import me.zhanghai.android.files.filelist.ui.page.CreateShortcutPage
import me.zhanghai.android.files.filelist.ui.page.NavigationPage
import me.zhanghai.android.files.filelist.ui.page.OpenAsPage
import me.zhanghai.android.files.filelist.ui.page.OpenApkPage
import me.zhanghai.android.files.filelist.ui.page.RenamePage
import me.zhanghai.android.files.filelist.ui.page.ReplacePage
import me.zhanghai.android.files.filelist.ui.page.StopJobPage
import me.zhanghai.android.files.filelist.ui.page.ViewSortPage
import me.zhanghai.android.files.filelist.ui.page.PermissionRationalePage
import me.zhanghai.android.files.fileproperties.FilePropertiesPage
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.compat.DocumentsContractCompat
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.storage.ServerChange
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.storage.createFormPage
import me.zhanghai.android.files.storage.findServerLinkPath
import me.zhanghai.android.files.storage.onServer
import me.zhanghai.android.files.storage.parseServerLink
import me.zhanghai.android.files.storage.serverAuthority
import me.zhanghai.android.files.storage.serverAuthorityOrNull
import me.zhanghai.android.files.storage.serverChange
import me.zhanghai.android.files.storage.serverFormPage
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.NavigationRoot
import me.zhanghai.android.files.navigation.NavigationRootMapLiveData
import me.zhanghai.android.files.provider.common.StorageSpace
import me.zhanghai.android.files.provider.archive.archiveRefresh
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchiveNameEncodingUnknown
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.archive.outermostFile
import me.zhanghai.android.files.provider.archive.toCurrentArchivePath
import me.zhanghai.android.files.provider.linux.isInStorageVolume
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.isLocalSymbolicLink
import me.zhanghai.android.files.provider.linux.isOnMissingVolume
import me.zhanghai.android.files.provider.linux.localRealPathOrNull
import me.zhanghai.android.files.provider.linux.storageVolumeRealPathOrNull
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ClosedFolderState
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.provider.root.isInClosedFolder
import me.zhanghai.android.files.settings.AddBookmarkPage
import me.zhanghai.android.files.settings.ArchiveNameEncodings
import me.zhanghai.android.files.settings.FileSortOptions
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.settings.OpenApkDefaultAction
import me.zhanghai.android.files.settings.PathSettings
import me.zhanghai.android.files.settings.PickStartDirectory
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.asFileNameOrNull
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.flatMapLatestWithoutJoin
import me.zhanghai.android.files.util.getParcelableExtraSafe
import me.zhanghai.android.files.util.takeIfNotEmpty
import me.zhanghai.android.files.util.valueCompat

// Переходы, источник списка и его ответы, режим панели — D: по ним виден порядок смены частей экрана; что из этого
// попало в кадр — FileListScreenTrace
private val log = Logger("FileList")

// TODO: Use SavedStateHandle to save state.
// The state and the actions of the main screen;
// FileListActivity executes the one-time events.
class FileListViewModel : ViewModel(), FileItemListener {
    private val trailLiveData = TrailLiveData()
    val hasTrail: Boolean
        get() = trailLiveData.value != null
    val pendingState: Parcelable?
        get() = trailLiveData.valueCompat.pendingState

    var windowTaskId: Int? = null // задача этого окна (FileListActivity): над ним — вопросы операций, начатых здесь

    // The scroll position of the list, updated by FileListActivity; saved in the trail
    // when navigating away.
    var scrollPosition = ScrollPosition(0, 0)

    // isEntry — папка из панели мест: «Назад» не поднимется выше корня её хранилища (TrailData); путь через системную
    // ссылку (/sdcard/…) — по реальному пути. Крошки — как есть
    fun navigateTo(path: Path, isEntry: Boolean = false) {
        if (!isEntry) {
            navigateToPath(path, isEntry = false)
            return
        }
        withStorageVolumePath(path) { directory, _ -> navigateToPath(directory, isEntry = true) }
    }

    private fun navigateToPath(path: Path, isEntry: Boolean) {
        log.d { "Переход: ${path.toLogString()}${if (isEntry) ", место" else ""}" }
        revealPath = null
        changeListSource {
            collapseSearch()
            trailLiveData.navigateTo(scrollPosition, path, isEntry)
        }
    }

    // Прыжок: «Назад» в папке прыжка вернёт сюда (TrailData). revealPath — файл, который подсветить в папке прыжка.
    // Путь через системную ссылку (/sdcard/…) — по реальному пути
    private fun jumpTo(path: Path, revealPath: Path? = null, search: JumpSearch? = null) {
        withStorageVolumePath(path) { directory, isReal ->
            log.d { "Прыжок: ${directory.toLogString()}${search?.let { ", из поиска «${it.query}»" }.orEmpty()}" }
            this.revealPath = if (isReal && revealPath != null) directory.resolve(revealPath.fileName) else revealPath
            changeListSource {
                collapseSearch()
                trailLiveData.jumpTo(scrollPosition, directory, search)
            }
        }
    }

    // Папка из списка: из результатов поиска — прыжок с запросом и, если поиск закончился (или оборвался — тогда и с
    // причиной), результатами (кеш для возврата); системная ссылка в том (sdcard в Root) — прыжок по реальному пути,
    // «Назад» вернёт; иначе — переход
    private fun openDirectory(path: Path) {
        val searchState = searchState
        val fileList = _fileList.value
        val results = SearchRead(fileList.stateful, fileList.failure)
            .takeIf { fileList.isSearch && fileList.stateful !is Loading }
        withStorageVolumePath(path) { directory, isReal ->
            when {
                searchState.isSearching -> jumpTo(directory, search = JumpSearch(searchState.query, results))
                isReal -> jumpTo(directory)
                else -> navigateToPath(directory, isEntry = false)
            }
        }
    }

    // Локальный путь вне томов хранилищ, который на деле в томе (/sdcard/…), — по реальному пути (realpath в фоне,
    // isReal = true); остальные — сразу. Списка системных ссылок нет: решает ФС
    private fun withStorageVolumePath(path: Path, onPath: (path: Path, isReal: Boolean) -> Unit) {
        if (!path.isLinuxPath || path.isInStorageVolume) {
            onPath(path, false)
            return
        }
        viewModelScope.launch {
            val realPath = withContext(Dispatchers.IO) { path.storageVolumeRealPathOrNull() }
            if (realPath != null) onPath(realPath, true) else onPath(path, false)
        }
    }

    // То же сразу, в этом потоке: только при открытии окна (start())
    private fun Path.inStorageVolume(): Path = storageVolumeRealPathOrNull() ?: this

    // «Перейти к реальному пути» у крошки: та же папка без ссылок в пути — прыжком, «Назад» вернёт
    fun navigateToRealPath(path: Path) {
        viewModelScope.launch {
            val realPath = withContext(Dispatchers.IO) { path.localRealPathOrNull() }
            if (realPath == null) {
                sendEvent(FileListEvent.ShowToast(R.string.file_list_real_path_error))
                return@launch
            }
            if (realPath != currentPath) jumpTo(realPath)
        }
    }

    // «Перейти к цели» ссылки на файл: после загрузки папки цели прокрутить к файлу и подсветить его
    private var revealPath: Path? = null
    private var highlightJob: Job? = null

    override fun navigateToSymbolicLinkTarget(file: FileItem) {
        val navigation = symbolicLinkNavigation(file) ?: return
        if (navigation.directory == currentPath && !searchState.isSearching) { // цель в этой же папке: список уже есть
            revealPath = navigation.revealPath
            revealPendingPath()
            return
        }
        jumpTo(navigation.directory, navigation.revealPath)
    }

    private fun revealPendingPath() {
        val path = revealPath ?: return
        if (searchState.isSearching || path.parent != currentPath) return
        revealPath = null
        val index = _uiState.value.content.files.indexOfFirst { it.path == path }
        if (index == -1) return // скрыт или уже удалён — просто открыта папка

        _events.trySend(FileListEvent.ScrollTo(ScrollPosition(index, 0)))
        highlightJob?.cancel()
        _uiState.update { it.copy(content = it.content.copy(highlightedPath = path)) }
        highlightJob = viewModelScope.launch {
            delay(HIGHLIGHT_MILLIS)
            _uiState.update { it.copy(content = it.content.copy(highlightedPath = null)) }
        }
    }

    fun navigateToRoot(path: Path) {
        log.d { "Место: ${path.toLogString()}" }
        revealPath = null
        changeListSource {
            collapseSearch()
            trailLiveData.navigateToRoot(scrollPosition, path)
        }
    }

    // Сервер, добавленный по ссылке из другого приложения: панель мест закрыть, открыть его папку; ссылка вела на файл —
    // подсветить его (fileName)
    fun openAddedServer(directory: Path, fileName: String?) {
        navigationStack.backToRoot()
        setNavigationOpen(false)
        endSelectionForNewList()
        navigateToRoot(directory)
        revealPath = fileName?.let { directory.resolve(it) }
    }


    // Вверх или, в папке прыжка, обратно туда, откуда прыгнули; прыгнули из результатов поиска — к ним
    fun navigateBack(): Boolean {
        revealPath = null
        val from = trailLiveData.value?.currentPath
        val jumpSearch = trailLiveData.value?.backSearch
        return changeListSource {
            if (!trailLiveData.navigateBack()) return@changeListSource false
            log.d {
                "Назад: ${from.toLogString()} → ${currentPath.toLogString()}" +
                    jumpSearch?.let { ", к результатам «${it.query}»" }.orEmpty()
            }
            jumpSearch?.let { restoreSearch(it) }
            true
        }
    }

    // Результаты поиска, к которым вернулись из прыжка: их показывает loadFileList() вместо нового поиска, если
    // папка и запрос те же
    private var restoredSearch: Pair<Path, JumpSearch>? = null

    // Поле с тем же запросом, без клавиатуры: смотрят результаты, а не вводят запрос
    private fun restoreSearch(jumpSearch: JumpSearch) {
        cancelSearchDelay()
        restoredSearch = trailLiveData.valueCompat.currentPath to jumpSearch
        searchViewQuery = jumpSearch.query
        _uiState.update { it.copy(topBar = it.topBar.copy(isSearchFocusRequested = false)) }
        isSearchViewExpanded = true
        search(jumpSearch.query)
    }

    val currentPathLiveData = trailLiveData.map { it.currentPath }
    val currentPath: Path
        get() = trailLiveData.valueCompat.currentPath // не из map: он обновляется, только пока его наблюдают

    private var searchState = SearchState(false, "")
    private var isSearchStopped = false // поиск остановили кнопкой: тот же запрос ищется заново, а не пропускается
    private var isSearchRestartPending = false // тот же поиск заново, а его первого ответа ещё нет

    // A new query is a new list: the selection ends (see endSelectionForNewList()).
    private fun search(query: String) {
        if (searchState.isSearching && searchState.query == query) {
            if (isSearchStopped) restartSearch()
            updateRefreshViews()
            return
        }
        log.d { "Поиск: «$query»" }
        endSelectionForNewList()
        searchState = SearchState(true, query)
        isSearchStopped = false
        isSearchRestartPending = false
        publishListSource()
        updateRefreshViews()
    }

    private fun stopSearching() {
        if (!searchState.isSearching) {
            return
        }
        log.d { "Поиск остановлен" }
        searchState = SearchState(false, "")
        isSearchStopped = false
        isSearchRestartPending = false
        publishListSource()
        updateRefreshViews()
    }

    // Тот же запрос заново (обновление в поиске): найденное остаётся до первой порции новых результатов (searchFiles)
    private fun restartSearch() {
        log.d { "Поиск заново: «${searchState.query}»" }
        isSearchStopped = false
        isSearchRestartPending = true
        reload()
        updateRefreshViews()
    }

    // Тап по крутящемуся «Обновить» — на панели (владелец, 2026-12-17) или на отметке островка: поиск, который ждёт
    // секунду или идёт, останавливается — найденное остаётся; перечитывание папки прерывается — остаётся прежний список.
    // Отметка, если была, остаётся. Не было — не появляется: остановил сам
    fun stopRefresh() {
        if (!isSearchWorking && !refreshIndicator.isShown) return
        if (isSearchWorking) {
            log.d { "Поиск остановлен кнопкой" }
            cancelSearchDelay()
            if (isSearchInProgress) {
                isSearchStopped = true
                isSearchRestartPending = false
                searchStops.tryEmit(Unit)
            }
        } else {
            log.d { "Перечитывание папки остановлено кнопкой" }
            directoryReadStops.tryEmit(Unit)
        }
        updateRefreshViews()
    }

    // Поиск идёт: на экране не готовый ответ текущего поиска
    private val isSearchInProgress: Boolean
        get() {
            val fileList = _fileList.value
            return searchState.isSearching && (isSearchRestartPending ||
                fileList.source?.searchState !== searchState || fileList.stateful is Loading)
        }

    // Поиск ждёт секунду после ввода (debounceSearch) или идёт
    private val isSearchWorking: Boolean
        get() = isSearchViewExpanded && (searchJob?.isActive == true || isSearchInProgress)

    // Кто показывает работу (владелец, 2026-12-17). «Обновить» на панели (TopBar.isRefreshInTopBar) крутится, пока ищет
    // поиск — как бы он ни начался: вводом, Enter, «потянуть вниз», «Обновить», Ctrl+R — или перечитывается папка
    // (RefreshIndicator). На островке отметка «Список не обновлён» или «Найдено не всё» — крутится и её ↻ (владелец,
    // 2026-12-28: оба значка). Ни кнопки, ни отметки — перечитывание папки показывает кружок поверх списка
    private fun updateRefreshViews() {
        val topBar = _uiState.value.topBar
        val isInTopBar = topBar.isRefreshInTopBar
        val running = isSearchWorking || isInTopBar && refreshIndicator.isShown
        if (running != topBar.isRefreshRunning) {
            log.d { if (running) "Обновить: крутится" else "Обновить: остановлен" }
        }
        _uiState.update {
            it.copy(
                topBar = it.topBar.copy(isRefreshRunning = running),
                content = it.content.withRefreshOverlay(
                    refreshIndicator.isShown && !isInTopBar && it.refreshFailure == null
                ),
                refreshFailure = it.refreshFailure?.let { failure ->
                    failure.copy(isRetrying = isRetryRunning(failure.isSearch))
                },
            )
        }
    }

    // Крутится ли ↻ отметки: у поиска — пока ищет, у папки — пока перечитывается
    private fun isRetryRunning(isSearch: Boolean): Boolean = if (isSearch) isSearchWorking else refreshIndicator.isShown

    // The files of the current directory or the search results. The directory is read again when
    // it changes, but only while the screen collects the list (see directoryFiles()).
    private val _fileList = MutableStateFlow(DirectoryFileList(null, null, false, Loading(null)))
    val fileListStateful: Stateful<List<FileItem>>
        get() = _fileList.value.stateful
    private val isFileListShown = _fileList.subscriptionCount
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val fileListReloads =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val searchStops =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val directoryReadStops =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val screenReturns =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // Вернулись в приложение (Activity.onRestart): список сервера или архива мог устареть (directoryFiles). Не по
    // isFileListShown: он гаснет через 5 с после ухода, а свёрнутый процесс телефон может заморозить раньше — тогда не
    // погаснет вовсе
    fun onScreenReturn() {
        screenReturns.tryEmit(Unit)
        ClosedFolders.updateState()
    }

    // Обновление готового списка папки: по просьбе — сразу, само — если перечитывание дольше 0,5 с. Показывает его
    // крутящееся «Обновить» на панели или на отметке «Список не обновлён» (хоть один оборот), а без них — кружок поверх
    // списка, не меньше 1,5 с
    private val refreshIndicator = RefreshIndicator(
        viewModelScope,
        hasMinShown = { !_uiState.value.topBar.isRefreshInTopBar && _uiState.value.refreshFailure == null },
    ) { updateRefreshViews() }

    // Кружок поверх списка: обновление папки идёт, а «Обновить» на панели нет. Нет ли и отметки — проверять отдельно
    private val isRefreshOverlayShown: Boolean
        get() = refreshIndicator.isShown && !_uiState.value.topBar.isRefreshInTopBar

    // Что показывает список: папка и поиск в ней — одним значением. Путь и поиск часто меняются вместе (прыжок из
    // результатов, место или крошка во время поиска, «Назад» к результатам) — это одна транзакция (changeListSource):
    // иначе список увидел бы промежуточную пару и на кадр показал бы прежнюю папку. TrailData и SearchState сравниваются по
    // экземпляру: любая смена цепочки перечитывает список, даже в той же папке (и забирает pendingState), а повторная
    // публикация того же — нет
    private data class ListSource(val trail: TrailData, val searchState: SearchState)

    private val listSource = MutableStateFlow<ListSource?>(null)
    private var isListSourceHeld = false
    private var listSourceMillis = 0L // журнал: сколько панель и крошки ждали список (updateTopFrame)

    // Переход со сдвигом экрана (FileListFolderTransition) экран объявляет заранее (expectAnimatedTransition): новая
    // папка на экране сразу, её загрузку прячет сдвиг. Остальные переходы держат прежний список (onFileListChanged)
    private var animatedTransitionMillis = 0L
    private var animatedListSource: ListSource? = null

    init {
        viewModelScope.launch { trailLiveData.asFlow().collect { publishListSource() } }
        loadFileList()
    }

    // Следующий переход (не позже ANIMATED_TRANSITION_TIMEOUT_MILLIS — открылся файл, а не папка) — со сдвигом экрана
    fun expectAnimatedTransition() {
        animatedTransitionMillis = SystemClock.uptimeMillis()
    }

    private fun publishListSource() {
        if (isListSourceHeld) return
        val trail = trailLiveData.value ?: return // до start()
        val source = ListSource(trail, searchState)
        if (source == listSource.value) return
        val now = SystemClock.uptimeMillis()
        animatedListSource =
            source.takeIf { now - animatedTransitionMillis <= ANIMATED_TRANSITION_TIMEOUT_MILLIS }
        animatedTransitionMillis = 0L
        log.d {
            val what = if (searchState.isSearching) "поиск «${searchState.query}»" else "папка"
            val how = if (animatedListSource != null) ", со сдвигом" else ""
            "Источник списка: ${trail.currentPath.toLogString()}, $what$how"
        }
        listSourceMillis = now
        listSource.value = source
    }

    // Изменения внутри — одна публикация в конце; вложенный — внутри внешнего. Панель и крошки внутри не меняются:
    // наблюдатели LiveData на Main.immediate срабатывают сразу, до публикации — решает конец перехода (updateTopFrame)
    private inline fun <T> changeListSource(change: () -> T): T {
        if (isListSourceHeld) return change()
        isListSourceHeld = true
        try {
            return change()
        } finally {
            isListSourceHeld = false
            publishListSource()
            updateTopFrame()
        }
    }

    // A new directory or search interrupts the unfinished read of the previous one and doesn't wait for it to end: a
    // silent server would hold the screen until the timeout.
    private fun loadFileList() {
        viewModelScope.launch {
            listSource
                .filterNotNull()
                .flatMapLatestWithoutJoin { source ->
                    val path = source.trail.currentPath
                    val searchState = source.searchState
                    refreshIndicator.reset()
                    val breadcrumbs = breadcrumbData(source.trail, NavigationRootMapLiveData.valueCompat, emptySet())
                    folderCache.setPosition(source.trail.trail, path, breadcrumbs.swipeNeighbors())
                    // Папки выше — по крошкам на момент открытия: вынут карту — корня её хранилища уже не будет
                    val upperDirectories = breadcrumbs.paths.take(breadcrumbs.selectedIndex).asReversed()
                    if (searchState.isSearching) {
                        val cached = restoredSearch
                            ?.takeIf { (directory, search) -> directory == path && search.query == searchState.query }
                            ?.second
                            ?.results
                        restoredSearch = null
                        cached?.let { log.d { "Результаты поиска из прыжка: ${it.stateful.value?.size}" } }
                        path.searchFiles(searchState.query, fileListReloads, searchStops, cached, upperDirectories)
                            .map { DirectoryFileList(source, path, true, it.stateful, failure = it.failure) }
                    } else {
                        val copy = folderCache.getCopy(path)
                        isCachedFileListPending = copy != null
                        copy?.let { log.d { "Список из кэша: ${it.files.size}" } }
                        path.directoryFiles(
                            isShown = isFileListShown,
                            reloads = fileListReloads,
                            stops = directoryReadStops,
                            returns = screenReturns,
                            copy = copy,
                            upperDirectories = upperDirectories,
                        )
                            .onEach { updateFolderCache(path, it) }
                            .map {
                                DirectoryFileList(
                                    source, path, false, it.stateful, it.isRereading, it.failure, it.readTimeMillis
                                )
                            }
                    }
                }
                .collect {
                    if (BuildConfig.DEBUG) logFileList(it)
                    val hadRefreshFailure = _fileList.value.refreshFailure != null
                    _fileList.value = it
                    if (hadRefreshFailure != (it.refreshFailure != null)) {
                        // Отметка появилась — кружок поверх списка уступает ей сразу, а её ↻ ещё не крутится; ушла — вместе
                        // с крутящимся ↻, кружок вместо него не нужен
                        refreshIndicator.reset()
                    }
                    refreshIndicator.setRereading(it.isRereading)
                    if (it.isSearch) isSearchRestartPending = false
                    updateRefreshViews()
                }
        }
    }

    private fun updateFolderCache(path: Path, read: DirectoryRead<FileItem>) {
        if (!read.isAnswer) return
        val files = (read.stateful as? Success)?.value
        val readTimeMillis = read.readTimeMillis
        if (files != null && readTimeMillis != null) {
            folderCache.onCurrentRead(path, DirectoryCopy(files, readTimeMillis))
        } else if (read.failure is DirectoryNotFoundException) {
            folderCache.forget(path)
        }
    }

    // Только debug (v и d); каждая часть идущего поиска — v: их много
    private fun logFileList(fileList: DirectoryFileList) {
        val stateful = fileList.stateful
        val message = {
            val kind = if (fileList.isSearch) "поиск" else "папка"
            val count = stateful.value?.let { " (${it.size})" }.orEmpty()
            val status = when (stateful) {
                is Loading -> "загрузка"
                is Success -> "готово"
                is Failure -> "ошибка ${stateful.throwable.javaClass.simpleName}"
            }
            "Список: ${fileList.directory.toLogString()}, $kind, $status$count"
        }
        if (fileList.isSearch && stateful is Loading && !stateful.value.isNullOrEmpty()) {
            log.v(message = message)
        } else {
            log.d(message = message)
        }
    }

    // Список вместе с путём своей папки и тем, поиск это или папка: ответ прежней папки или поиска, оставшийся в буфере
    // flatMapLatestWithoutJoin после смены пути или закрытия поиска, не подпишется новыми; одинаковые списки разных
    // папок (пустые) — разные значения StateFlow. source — переход, к которому относится ответ: панель и крошки ждут
    // ответ последнего (updateTopFrame). isRereading — список папки на экране, а она читается заново (RefreshIndicator);
    // failure — DirectoryRead или SearchRead; readTimeMillis — DirectoryRead, у поиска его нет
    private data class DirectoryFileList(
        val source: ListSource?,
        val directory: Path?,
        val isSearch: Boolean,
        val stateful: Stateful<List<FileItem>>,
        val isRereading: Boolean = false,
        val failure: Throwable? = null,
        val readTimeMillis: Long? = null,
    ) {
        // Почему список на экране — прежний, а у поиска — неполный: отметка на островке. Показать нечего — ошибка вместо
        // списка (Content.error); у поиска это и пустой список: прежний список папки может быть пустым, а находки — нет
        val refreshFailure: Throwable?
            get() = failure.takeIf { if (isSearch) !stateful.value.isNullOrEmpty() else stateful.value != null }
    }

    // На экране результаты поиска, а не список папки — по списку, который разложил onFileListChanged, а не по
    // searchState: поиск закрывают раньше, чем приходит список папки
    private var isSearchListShown = false

    // Кэш списков папок крошек — при настройке «Листание папок свайпом»: папка крошки открывается сразу со списком
    // (сдвиг экрана, FileListFolderTransition) и перечитывается в фоне; соседи свайпа держатся свежими (FolderCache).
    // Только папки ряда крошек, без поиска; настройка выключена — кэша нет
    private val folderCache =
        FolderCache(viewModelScope, isFileListShown) { Settings.FILE_LIST_FOLDER_SWIPE.valueCompat }
    private var isCachedFileListPending = false // первый Success новой папки — из кэша: прокрутка — её, а не прежней
    private val folderSorter = FolderSorter()

    init {
        viewModelScope.launch { Settings.FILE_LIST_FOLDER_SWIPE.asFlow().collect { folderCache.onEnabledChanged() } }
    }

    fun hasCachedFileList(path: Path): Boolean = folderCache.get(path) != null

    // Соседняя папка при свайпе по крошкам: список из кэша с её видом, сортировкой и прокруткой; нет в кэше — загрузка.
    // Отметок и подсветки нет: при переходе их тоже не будет
    internal fun folderPreview(path: Path): FolderTransitionOutgoing {
        val files = folderCache.get(path)
        val topBar = _uiState.value.topBar
        val viewType = PathSettings.getFileListViewType(path).value ?: Settings.FILE_LIST_VIEW_TYPE.valueCompat
        val sortOptions =
            PathSettings.getFileListSortOptions(path).value ?: Settings.FILE_LIST_SORT_OPTIONS.valueCompat
        val shownFiles = files?.let { folderSorter.sort(path, it, topBar.showHiddenFiles, sortOptions) }
        val content = _uiState.value.content.copy(
            files = shownFiles.orEmpty(),
            isRefreshing = false,
            isLoading = shownFiles == null,
            error = null,
            isEmpty = shownFiles?.isEmpty() == true,
            viewType = viewType,
            isSelectionMode = false,
            selectedPaths = emptySet(),
            highlightedPath = null,
            isStorageAccessMissing = isStorageAccessMissing(path),
            directory = path,
            isSearch = false,
        )
        val scrollPosition = trailLiveData.valueCompat.stateOf(path) as? ScrollPosition ?: ScrollPosition(0, 0)
        return FolderTransitionOutgoing(content, scrollPosition)
    }

    fun reload() {
        val path = currentPath
        if (path.isArchivePath) {
            path.archiveRefresh()
        }
        if (path.isInClosedFolder) ClosedFolders.forgetRefusal()
        fileListReloads.tryEmit(Unit)
    }

    // Доступ к закрытым папкам получен (Shizuku запустили, разрешили, выбрали другой путь), а на экране ошибка такой папки —
    // прочитать заново
    private fun onClosedFolderStateChanged(state: ClosedFolderState) {
        val previous = _uiState.value.closedFolderState
        _uiState.update { it.copy(closedFolderState = state) }
        val isReady = state.access != ClosedFolderAccess.ORDINARY && state.problem == null
        val wasReady = state.access == previous.access && previous.problem == null
        if (!isReady || wasReady || _fileList.value.failure == null || !currentPath.isInClosedFolder) return
        log.d { "Доступ к закрытым папкам получен — папка с ошибкой читается заново" }
        reload()
    }

    fun openClosedFolderPage() {
        windowStack.reset(ClosedFolderPage)
    }

    // Кнопка ошибки сервера вместо списка: его параметры подключения; среди хранилищ его нет — форма добавления
    fun openServerForm() {
        val page = currentPath.serverFormPage(storages)
        if (page != null) windowStack.reset(page) else refresh()
    }

    // Сервер, которого не было в хранилищах, добавлен с экрана ошибки: с тем же адресом и логином папка перечитается сама
    // (onStoragesChanged), с другими — та же папка на нём
    internal fun onRemovedServerAdded(server: Storage) {
        windowStack.close()
        val authority = currentPath.serverAuthorityOrNull ?: return
        if (authority != serverAuthority(server)) moveToServer(authority, server)
    }

    private var storages = Settings.STORAGES.valueCompat // прежние, до onStoragesChanged

    // Серверу открытой папки сменили адрес или логин — та же папка на нём: на прежнем её уже не открыть. Сменили пароль,
    // добавили снова или удалили, а на экране ошибка — прочитать заново. Имя и видимость — не повод: имя сохраняется на
    // каждую букву, а лишние попытки входа сервер может наказать
    private fun onStoragesChanged(storages: List<Storage>) {
        val previous = this.storages
        this.storages = storages
        val authority = currentPath.serverAuthorityOrNull ?: return
        when (val change = serverChange(authority, previous, storages)) {
            ServerChange.None -> {}
            ServerChange.Login -> if (_fileList.value.failure != null) {
                log.d { "Вход на сервер сменился — папка с ошибкой читается заново" }
                reload()
            }
            is ServerChange.Address -> moveToServer(authority, change.server)
        }
    }

    private fun moveToServer(oldAuthority: Any, server: Storage) {
        log.d { "Адрес или логин сервера сменился — та же папка на нём" }
        endSelectionForNewList()
        revealPath = null
        changeListSource { trailLiveData.replacePaths(scrollPosition) { it.onServer(oldAuthority, server) } }
    }

    // Карту или флешку подключили, а на экране «не подключена», или вынули, а на экране список или другая ошибка: чтение
    // могло кончиться раньше, чем Android сообщил о томе
    private fun onStorageVolumesChanged() {
        val isMissing = currentPath.outermostFile.isOnMissingVolume
        val failure = _fileList.value.failure as? DirectoryNotFoundException
        if (isMissing == (failure?.missingPlace == MissingPlace.VOLUME)) return
        log.d { "Карта или флешка ${if (isMissing) "вынута" else "подключена"} — папка читается заново" }
        reload()
    }

    // «Обычный доступ» в окне метки. Закрытая папка так не откроется — окно уходит в папку по умолчанию, как при чистом
    // запуске; закрыта и она — в память телефона. Остальные окна остаются в своих папках (владелец, 2026-12-31)
    fun switchToOrdinaryAccess() {
        ClosedFolders.changeAccess(ClosedFolderAccess.ORDINARY)
        if (!currentPath.isInClosedFolder) return
        val directory = Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat.inStorageVolume().takeIf { !it.isInClosedFolder }
            ?: @Suppress("DEPRECATION") Paths.get(Environment.getExternalStorageDirectory().path)
        log.d { "Обычный доступ: из закрытой папки — в ${directory.toLogString()}" }
        endSelectionForNewList()
        revealPath = null
        changeListSource {
            collapseSearch()
            trailLiveData.resetTo(directory)
        }
    }

    // Обновление по просьбе пользователя (жест, кнопка «Обновить», меню, Ctrl+R): папка — кружок сразу и не меньше 1,5 с
    // — иначе быстрое обновление незаметно (RefreshIndicator); поиск — заново, крутилка на кнопке
    fun refresh() {
        if (refreshSearch()) return
        refreshIndicator.showNow()
        reload()
        readStorageSpace(force = true)
    }

    // В поле запрос: поиск по нему сразу — тот же запрос заново, другой (ждёт секунду, или поиск остановлен до начала) —
    // новый. Запроса нет — false: под полем список папки, обновляется она
    private fun refreshSearch(): Boolean {
        val query = searchViewQuery
        if (!isSearchViewExpanded || query.isEmpty()) return false
        cancelSearchDelay()
        if (searchState.isSearching && searchState.query == query) {
            restartSearch()
        } else {
            search(query)
        }
        return true
    }

    val searchViewExpandedLiveData = MutableLiveData(false)
    var isSearchViewExpanded: Boolean
        get() = searchViewExpandedLiveData.valueCompat
        set(value) {
            if (searchViewExpandedLiveData.valueCompat == value) {
                return
            }
            searchViewExpandedLiveData.value = value
        }

    private val _searchViewQueryLiveData = MutableLiveData("")
    var searchViewQuery: String
        get() = _searchViewQueryLiveData.valueCompat
        set(value) {
            if (_searchViewQueryLiveData.valueCompat == value) {
                return
            }
            _searchViewQueryLiveData.value = value
        }

    // Какие папки цепочки пути — символические ссылки: значок у крошки. lstat в своём процессе, без root, в фоне —
    // крошки сразу, значки следом
    private val linkPathsLiveData = MutableLiveData<Set<Path>>(emptySet())

    init {
        viewModelScope.launch {
            trailLiveData.asFlow()
                .map { it.trail }
                .distinctUntilChanged()
                .collectLatest { trail ->
                    linkPathsLiveData.value = withContext(Dispatchers.IO) {
                        trail.filterTo(mutableSetOf()) { it.isLocalSymbolicLink() }
                    }
                }
        }
    }

    // Крошки настоящего пути — для «Назад» (FileListRoot): переход уже сделан, даже если на экране ещё прежний список. На
    // экране — крошки списка на экране (FileListUiState.breadcrumbs)
    val breadcrumbLiveData: LiveData<BreadcrumbData> = BreadcrumbLiveData(trailLiveData, linkPathsLiveData)

    // Место хранилища под заголовком (владелец, 2026-12-11): при переходах по хранилищу — не чаще раза в минуту, после
    // фоновой операции и «Обновить» — сразу; пока читается и если не прочиталось — прежнее. Хранилище — корень крошек
    private var spaceRoot: NavigationRoot? = null
    private var spaceReadMillis = 0L
    private var spaceJob: Job? = null

    private fun onBreadcrumbChanged(data: BreadcrumbData) {
        val root = data.root
        if (root?.path != spaceRoot?.path) {
            spaceJob?.cancel()
            spaceReadMillis = 0L
            _uiState.update { it.copy(topBar = it.topBar.copy(storageSpace = null)) }
        }
        spaceRoot = root // и при том же пути: хранилище могли поправить
        _uiState.update { it.copy(topBar = it.topBar.copy(hasStorageSpace = root?.hasSpace == true)) }
        readStorageSpace(force = false)
    }

    private fun readStorageSpace(force: Boolean) {
        val root = spaceRoot ?: return
        if (!root.hasSpace || spaceJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (!force && spaceReadMillis != 0L && now - spaceReadMillis < SPACE_READ_INTERVAL_MILLIS) return

        spaceReadMillis = now
        spaceJob = viewModelScope.launch {
            // Сетевой вызов прерыванию не поддаётся — ждём только ответа, как StorageSpaceViewModel
            val request = CoroutineScope(Dispatchers.IO).async { root.readSpace() }
            val space = try {
                withTimeoutOrNull(SPACE_TIMEOUT_MILLIS) { request.await() }
            } catch (e: CancellationException) {
                request.cancel()
                throw e
            } catch (e: Exception) {
                log.w(e) { "Не удалось узнать место ${root.path.toLogString()}" }
                return@launch
            }
            if (space == null) {
                request.cancel()
                if (_uiState.value.topBar.storageSpace == null) { // не сообщает — строку под заголовком не держим
                    _uiState.update { it.copy(topBar = it.topBar.copy(hasStorageSpace = false)) }
                }
                return@launch
            }
            _uiState.update { it.copy(topBar = it.topBar.copy(storageSpace = space)) }
        }
    }

    // Кодировку имён сменили — для архива (в этом окне или в другом) или в настройках
    init {
        viewModelScope.launch {
            merge(
                ArchiveNameEncodings.choiceChanges,
                Settings.ARCHIVE_FILE_NAME_ENCODING.asFlow().distinctUntilChanged().drop(1),
            ).collect { onArchiveNameEncodingChanged() }
        }
    }

    // Папки архивов в цепочке — по путям с новыми именами, список — заново. Пути ждут, если архив в это время читается
    private suspend fun onArchiveNameEncodingChanged() {
        updatePasteStateArchivePaths()
        val archivePaths = trailLiveData.value?.allPaths.orEmpty().filter { it.isArchivePath }.distinct()
        if (archivePaths.isEmpty()) return
        val newPaths = withContext(Dispatchers.IO) { archivePaths.associateWith { it.toCurrentArchivePath() } }
        log.d { "Кодировка имён в архиве: путей с новыми именами — ${newPaths.count { (old, new) -> old != new }}" }

        if (currentPath.isArchivePath) endSelectionForNewList()
        archivePaths.forEach { folderCache.forget(it) }
        changeListSource { trailLiveData.replacePaths(scrollPosition) { newPaths[it] ?: it } }
    }

    // «Копировать» из архива до смены кодировки — вставить уже с новыми именами
    private suspend fun updatePasteStateArchivePaths() {
        val files = pasteState.files.filter { it.path.isArchivePath }
        if (files.isEmpty()) return
        val newFiles = withContext(Dispatchers.IO) {
            files.associateWith { file ->
                val path = file.path.toCurrentArchivePath()
                if (path != file.path) runCatching { path.loadFileItem() }.getOrNull() else null
            }
        }
        val pasteState = pasteState
        for ((file, newFile) in newFiles) {
            if (newFile != null && pasteState.files.remove(file)) pasteState.files.add(newFile)
        }
        _pasteStateLiveData.value = pasteState
    }

    private val _viewTypeLiveData = FileViewTypeLiveData(currentPathLiveData)
    val viewTypeLiveData: LiveData<FileViewType> = _viewTypeLiveData
    var viewType: FileViewType
        get() = _viewTypeLiveData.valueCompat
        set(value) {
            _viewTypeLiveData.putValue(value)
        }

    private val _sortOptionsLiveData = FileSortOptionsLiveData(currentPathLiveData)
    val sortOptionsLiveData: LiveData<FileSortOptions> = _sortOptionsLiveData
    val sortOptions: FileSortOptions
        get() = _sortOptionsLiveData.valueCompat

    fun setSortBy(by: By) = _sortOptionsLiveData.putBy(by)

    fun setSortOrder(order: Order) = _sortOptionsLiveData.putOrder(order)

    fun setSortDirectoriesFirst(isDirectoriesFirst: Boolean) =
        _sortOptionsLiveData.putIsDirectoriesFirst(isDirectoriesFirst)

    private val _viewSortPathSpecificLiveData =
        FileViewSortPathSpecificLiveData(currentPathLiveData)
    val viewSortPathSpecificLiveData: LiveData<Boolean>
        get() = _viewSortPathSpecificLiveData
    var isViewSortPathSpecific: Boolean
        get() = _viewSortPathSpecificLiveData.valueCompat
        set(value) {
            _viewSortPathSpecificLiveData.putValue(value)
        }

    private var viewSortOpening: ViewSortOpening? = null // для «Только для этой папки» после изменений

    private val _pickOptionsLiveData = MutableLiveData<PickOptions?>()
    val pickOptionsLiveData: LiveData<PickOptions?>
        get() = _pickOptionsLiveData
    var pickOptions: PickOptions?
        get() = _pickOptionsLiveData.value
        set(value) {
            _pickOptionsLiveData.value = value
        }

    var isCreateFileNameEditInitialized: Boolean = false

    private val _selectedFilesLiveData = MutableLiveData(fileItemSetOf())
    val selectedFilesLiveData: LiveData<FileItemSet>
        get() = _selectedFilesLiveData
    val selectedFiles: FileItemSet
        get() = _selectedFilesLiveData.valueCompat

    override fun selectFile(file: FileItem, selected: Boolean) {
        selectFiles(fileItemSetOf(file), selected)
    }

    // Selecting a file starts the selection mode.
    override fun selectFiles(files: FileItemSet, selected: Boolean) {
        if (selected) {
            startSelectionMode()
        }
        val selectedFiles = _selectedFilesLiveData.valueCompat
        // The logic is in FileListUiLogic.kt, for unit tests.
        if (selectedFiles.select(files, selected)) {
            _selectedFilesLiveData.value = selectedFiles
        }
    }

    // An action on files deselects them; when it deselects the last ones, the selection mode ends.
    private fun deselectAfterAction(files: FileItemSet) {
        val selectedFiles = _selectedFilesLiveData.valueCompat
        if (!selectedFiles.select(files, false)) {
            return
        }
        _selectedFilesLiveData.value = selectedFiles
        if (selectedFiles.isEmpty()) {
            stopSelectionMode()
        }
    }

    // The selection mode: checkboxes on the items, the selection bar over the top bar. Started by the
    // button on the top bar or by selecting a file; stays on with nothing selected until closed.
    private val _selectionModeLiveData = MutableLiveData(false)
    val isSelectionMode: Boolean
        get() = _selectionModeLiveData.valueCompat

    fun startSelectionMode() {
        if (isSelectionMode) {
            return
        }
        _selectionModeLiveData.value = true
    }

    fun stopSelectionMode() {
        selectAllSnapshot = null
        isSelectionStartedBySelectAll = false
        clearSelectedFiles()
        if (!isSelectionMode) {
            return
        }
        _selectionModeLiveData.value = false
    }

    // Picking several files for another app: the selection mode is always on, a tap on a file
    // selects it, a tap on a directory goes into it, and the selection is kept across directories
    // and searches.
    private val isSelectionPersistent: Boolean
        get() = pickOptions?.allowMultiple == true

    // Another directory, a place, opening or closing the search, a new query: the selection lives
    // in one list, except when it is persistent.
    fun endSelectionForNewList() {
        if (isSelectionPersistent) {
            selectAllSnapshot = null // "Select all" toggles back within one list only
        } else {
            stopSelectionMode()
        }
    }

    fun replaceSelectedFiles(files: FileItemSet) {
        val selectedFiles = _selectedFilesLiveData.valueCompat
        if (selectedFiles == files) {
            return
        }
        selectedFiles.clear()
        selectedFiles.addAll(files)
        _selectedFilesLiveData.value = selectedFiles
    }

    override fun clearSelectedFiles() {
        val selectedFiles = _selectedFilesLiveData.valueCompat
        if (selectedFiles.isEmpty()) {
            return
        }
        selectedFiles.clear()
        _selectedFilesLiveData.value = selectedFiles
    }

    val pasteStateLiveData: LiveData<PasteState> = _pasteStateLiveData
    val pasteState: PasteState
        get() = _pasteStateLiveData.valueCompat

    fun addToPasteState(mode: PasteMode, files: FileItemSet) {
        val pasteState = _pasteStateLiveData.valueCompat
        // The logic is in FileListUiLogic.kt, for unit tests.
        if (pasteState.add(mode, files)) {
            _pasteStateLiveData.value = pasteState
        }
    }

    fun clearPasteState() {
        val pasteState = _pasteStateLiveData.valueCompat
        if (pasteState.files.isEmpty()) {
            return
        }
        pasteState.files.clear()
        _pasteStateLiveData.value = pasteState
    }

    private val _isRequestingStorageAccessLiveData = MutableLiveData(false)
    var isStorageAccessRequested: Boolean
        get() = _isRequestingStorageAccessLiveData.valueCompat
        set(value) {
            _isRequestingStorageAccessLiveData.value = value
        }

    private val _isRequestingNotificationPermissionLiveData = MutableLiveData(false)
    var isNotificationPermissionRequested: Boolean
        get() = _isRequestingNotificationPermissionLiveData.valueCompat
        set(value) {
            _isRequestingNotificationPermissionLiveData.value = value
        }

    // The screen state for Compose. No strings: Compose builds the text. The live data above and the file list are
    // observed only while the screen collects the state, otherwise the directory would reload in background.
    private val _uiState = MutableStateFlow(FileListUiState())
    internal val uiState: StateFlow<FileListUiState> = flow {
        breadcrumbInputs = null // крошки заново: место хранилища читается и при возврате на экран
        coroutineScope {
            launch { currentPathLiveData.asFlow().collect { onCurrentPathChanged() } }
            launch { searchViewExpandedLiveData.asFlow().collect { updateTopFrame() } }
            launch { NavigationRootMapLiveData.asFlow().collect { updateTopFrame() } }
            launch { linkPathsLiveData.asFlow().collect { updateTopFrame() } }
            launch { _searchViewQueryLiveData.asFlow().collect { onSearchViewQueryChanged(it) } }
            launch { viewTypeLiveData.asFlow().collect { onViewTypeChanged(it) } }
            launch {
                Settings.FILE_LIST_SEARCH_VIEW_TYPE.asFlow().collect { onSearchViewTypeChanged(it) }
            }
            launch { sortOptionsLiveData.asFlow().collect { onSortOptionsChanged(it) } }
            launch {
                Settings.FILE_LIST_SEARCH_DIRECTORIES_FIRST.asFlow()
                    .collect { onSearchDirectoriesFirstChanged(it) }
            }
            launch {
                viewSortPathSpecificLiveData.asFlow().collect { onViewSortPathSpecificChanged(it) }
            }
            launch { pickOptionsLiveData.asFlow().collect { onPickOptionsChanged(it) } }
            launch { selectedFilesLiveData.asFlow().collect { onSelectedFilesChanged(it) } }
            launch { _selectionModeLiveData.asFlow().collect { onSelectionModeChanged(it) } }
            launch { pasteStateLiveData.asFlow().collect { updateBottomBar() } }
            launch { Settings.FILE_NAME_ELLIPSIZE.asFlow().collect { onFileNameEllipsizeChanged(it) } }
            launch { _fileList.collect { onFileListChanged(it) } }
            launch { ClosedFolders.state.collect { onClosedFolderStateChanged(it) } }
            launch { Settings.STORAGES.asFlow().collect { onStoragesChanged(it) } }
            launch { StorageVolumeListLiveData.asFlow().collect { onStorageVolumesChanged() } }
            launch { FileJobService.jobFinishes.collect { readStorageSpace(force = true) } }
            launch {
                Settings.FILE_LIST_SHOW_HIDDEN_FILES.asFlow().collect { onShowHiddenFilesChanged(it) }
            }
            emitAll(_uiState)
        }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), _uiState.value)

    // One-time events for FileListActivity.
    private val _events = Channel<FileListEvent>(Channel.BUFFERED)
    internal val events: Flow<FileListEvent> = _events.receiveAsFlow()

    // Окна главного экрана — стеки страниц (ui/page/), показывает FileListRoot. Переживают пересоздание Activity, но не
    // выгрузку процесса — как диалоги экрана. Модальное окно на экране одно: все — в одном стеке, открываются reset();
    // ширину окна задаёт страница. Результат из фона страница принимает, только пока её запись в стеке (id записей не
    // повторяются)
    internal val windowStack = MftlrsPageStack("window")

    // Окно у кнопки «Вид и сортировка»: якорь — у стека
    internal val viewSortStack = MftlrsPageStack("viewSort")

    // Объяснение перед запросом разрешения: появляется при возврате на экран, в том числе поверх другого окна — поэтому
    // свой стек, не windowStack (reset закрыл бы окно пользователя)
    internal val permissionStack = MftlrsPageStack("permission")

    init {
        viewModelScope.launch { observePermissionStack() }
        viewModelScope.launch { resumeJobOnWindowClose() }
    }

    // Места: корень — NavigationPage, не снимается; глубже — страницы пунктов («О программе»). Открыта ли панель снизу
    // в узком окне — isNavigationOpen
    internal val navigationStack = MftlrsPageStack("navigation").apply { reset(NavigationPage) }

    private var lastIsSearching = false

    fun setNavigationOpen(open: Boolean) {
        _uiState.update { it.copy(isNavigationOpen = open) }
    }

    // The path the screen was last shown for; null until the first one.
    private var lastPath: Path? = null

    // Going to another directory in any way ends the selection mode: the selection is kept in
    // one directory only (see endSelectionForNewList()).
    private fun onCurrentPathChanged() {
        val path = currentPath
        if (lastPath != null && path != lastPath) {
            endSelectionForNewList()
        }
        lastPath = path
        _uiState.update { it.copy(topBar = it.topBar.copy(isLinuxPath = path.isLinuxPath)) }
        updateSelectionBar()
        updateBottomBar()
    }

    // Поле поиска на верхней панели и крошки — по списку на экране, а не по пути и поиску: при переходе меняются вместе с
    // первым ответом нового списка (onFileListChanged), без кадра новой панели или крошки над прежним списком. Поле
    // открыли или закрыли без смены списка, сменились места или значки ссылок — сразу
    private var shownListSource: ListSource? = null // чей список на экране
    private var frameSource: ListSource? = null // чьи панель и крошки на экране — для журнала
    private var breadcrumbInputs: BreadcrumbInputs? = null

    private data class BreadcrumbInputs(
        val trail: TrailData,
        val navigationRootMap: Map<Path, NavigationRoot>,
        val linkPaths: Set<Path>,
    )

    private fun updateTopFrame() {
        val source = shownListSource
        if (isListSourceHeld || source !== listSource.value) return // переход: ждём первый ответ нового списка
        if (source != null && source !== frameSource) {
            frameSource = source
            log.d { "Панель и крошки — со списком, через ${SystemClock.uptimeMillis() - listSourceMillis} мс" }
        }

        val expanded = isSearchViewExpanded
        if (_uiState.value.topBar.isSearchExpanded != expanded) {
            log.d { "Панель: ${if (expanded) "поле поиска" else "обычная"}" }
            _uiState.update { it.copy(topBar = it.topBar.copy(isSearchExpanded = expanded)) }
            updateViewType()
            updateRefreshViews()
        }

        val trail = source?.trail ?: return // до start()
        val inputs = BreadcrumbInputs(trail, NavigationRootMapLiveData.valueCompat, linkPathsLiveData.valueCompat)
        if (inputs == breadcrumbInputs) return
        breadcrumbInputs = inputs
        val breadcrumbs = breadcrumbData(inputs.trail, inputs.navigationRootMap, inputs.linkPaths)
        _uiState.update { it.copy(breadcrumbs = breadcrumbs) }
        onBreadcrumbChanged(breadcrumbs)
    }

    private fun onSearchViewQueryChanged(query: String) {
        _uiState.update { it.copy(topBar = it.topBar.copy(searchQuery = query)) }
    }

    // The view of the directory and of the search results; the shown one depends on the search.
    private var directoryViewType = FileViewType.LIST
    private var searchViewType = FileViewType.LIST

    private fun onViewTypeChanged(viewType: FileViewType) {
        directoryViewType = viewType
        updateViewType()
    }

    private fun onSearchViewTypeChanged(viewType: FileViewType) {
        searchViewType = viewType
        updateViewType()
    }

    private fun updateViewType() {
        val viewType = if (_uiState.value.topBar.isSearchExpanded) searchViewType else directoryViewType
        _uiState.update {
            it.copy(
                content = it.content.copy(viewType = contentViewType(it.content.directory)),
                topBar = it.topBar.copy(viewType = viewType),
            )
        }
    }

    // Вид и сортировка списка на экране — по его папке (Content.directory), а не по currentPath: путь меняется раньше,
    // чем приходит список новой папки, — иначе прежний список на кадр показался бы в виде новой. Прямо из настроек, не из
    // LiveData: их значение может прийти и позже списка. Вид поиска — у результатов и у списка под полем поиска на экране
    // (ещё без запроса): поле на экране меняется вместе со списком (updateTopFrame)
    private fun contentViewType(directory: Path?): FileViewType = when {
        isSearchListShown || _uiState.value.topBar.isSearchExpanded -> searchViewType
        directory == null -> directoryViewType
        else -> PathSettings.getFileListViewType(directory).value ?: Settings.FILE_LIST_VIEW_TYPE.valueCompat
    }

    private fun contentSortOptions(directory: Path): FileSortOptions =
        PathSettings.getFileListSortOptions(directory).value ?: Settings.FILE_LIST_SORT_OPTIONS.valueCompat

    // In the search the view and "Directories first" are for the results only.
    private fun selectViewType(viewType: FileViewType) {
        if (isSearchViewExpanded) {
            Settings.FILE_LIST_SEARCH_VIEW_TYPE.putValue(viewType)
        } else {
            this.viewType = viewType
        }
    }

    private fun toggleDirectoriesFirst() {
        if (isSearchViewExpanded) {
            Settings.FILE_LIST_SEARCH_DIRECTORIES_FIRST.putValue(
                !Settings.FILE_LIST_SEARCH_DIRECTORIES_FIRST.valueCompat
            )
        } else {
            setSortDirectoriesFirst(!sortOptions.isDirectoriesFirst)
        }
    }

    // Включение копирует в папку нынешние общие — с изменениями этого открытия панели; общие затем возвращаются к
    // тому, что было при открытии. Порядок «сначала изменить, потом включить» не меняет остальные папки
    private fun toggleViewSortPathSpecific() {
        if (isViewSortPathSpecific) {
            isViewSortPathSpecific = false
            return
        }

        isViewSortPathSpecific = true
        val defaults = viewSortDefaultsToRestore(viewSortOpening, currentPath, viewSortDefaults()) ?: return
        Settings.FILE_LIST_VIEW_TYPE.putValue(defaults.viewType)
        Settings.FILE_LIST_SORT_OPTIONS.putValue(defaults.sortOptions)
    }

    private fun viewSortDefaults() = ViewSortDefaults(
        viewType = Settings.FILE_LIST_VIEW_TYPE.valueCompat,
        sortOptions = Settings.FILE_LIST_SORT_OPTIONS.valueCompat,
    )

    private fun onSortOptionsChanged(sortOptions: FileSortOptions) {
        _uiState.update { it.copy(topBar = it.topBar.copy(sortOptions = sortOptions)) }
        updateFiles()
    }

    private fun onSearchDirectoriesFirstChanged(isDirectoriesFirst: Boolean) {
        _uiState.update {
            it.copy(topBar = it.topBar.copy(isSearchDirectoriesFirst = isDirectoriesFirst))
        }
        updateFiles()
    }

    private fun onViewSortPathSpecificChanged(pathSpecific: Boolean) {
        _uiState.update { it.copy(topBar = it.topBar.copy(isViewSortPathSpecific = pathSpecific)) }
    }

    // Hiding the hidden files deselects them: no selection is left out of sight. On the setting,
    // not on the menu item: Ctrl+H and another window change it too.
    private fun onShowHiddenFilesChanged(showHiddenFiles: Boolean) {
        _uiState.update { it.copy(topBar = it.topBar.copy(showHiddenFiles = showHiddenFiles)) }
        if (!showHiddenFiles) {
            deselectHiddenFiles()
        }
        updateFiles()
    }

    // The search directory while there are search results on the screen, otherwise null.
    private val searchDirectory: Path?
        get() = if (isSearchListShown) _uiState.value.content.directory else null

    private fun onFileNameEllipsizeChanged(fileNameEllipsize: TextUtils.TruncateAt) {
        _uiState.update { it.copy(content = it.content.copy(nameEllipsize = fileNameEllipsize)) }
    }

    // Переход без сдвига экрана (настройка свайпа выключена; место из панели, «Перейти к…», крошка без кэша), новая папка
    // читается с нуля: прежний список с панелью и крошками остаётся, пока не придёт новый, но не дольше
    // FOLDER_LOADING_HOLD_MILLIS, потом — заготовки строк. Быстрая папка сменяет список списком, без пустого экрана между
    // ними (владелец, 2026-12-17). Касания прежнего списка в это время не принимаются (isListHeld)
    private var heldFileListJob: Job? = null
    private var heldFileListMillis = 0L

    private fun onFileListChanged(fileList: DirectoryFileList) {
        val wasHeld = heldFileListJob != null
        val heldJob = heldFileListJob
        heldFileListJob = null
        heldJob?.cancel()
        if (isFolderLoadingToHold(fileList)) {
            if (!wasHeld) heldFileListMillis = SystemClock.uptimeMillis()
            log.d { "Прежний список держим: ${fileList.directory.toLogString()} читается" }
            _uiState.update { it.copy(isListHeld = true) }
            heldFileListJob = viewModelScope.launch {
                delay(FOLDER_LOADING_HOLD_MILLIS)
                heldFileListJob = null
                log.d { "Новый список не пришёл за $FOLDER_LOADING_HOLD_MILLIS мс — заготовки строк" }
                _uiState.update { it.copy(isListHeld = false) }
                showFileList(fileList)
            }
            return
        }
        if (wasHeld) {
            log.d { "Новый список пришёл через ${SystemClock.uptimeMillis() - heldFileListMillis} мс удержания" }
            _uiState.update { it.copy(isListHeld = false) }
        }
        showFileList(fileList)
    }

    // Папка с нуля (не поиск, файлов ещё нет) после перехода без сдвига, а на экране — готовый прежний список
    private fun isFolderLoadingToHold(fileList: DirectoryFileList): Boolean {
        val source = fileList.source ?: return false
        val stateful = fileList.stateful
        val shownSource = shownListSource ?: return false // первый список: держать нечего
        return !fileList.isSearch && stateful is Loading && stateful.value == null && source !== shownSource &&
            source !== animatedListSource && !_uiState.value.content.isLoading
    }

    private fun showFileList(fileList: DirectoryFileList) {
        val directory = fileList.directory ?: currentPath // null — начальное значение, до первого чтения
        val stateful = fileList.stateful
        val files = stateful.value
        val isSearching = fileList.isSearch
        val throwable = (stateful as? Failure)?.throwable
        // По пути — файл (путь хранилища, ссылка на сервер, «Перейти к…»): вместо ошибки — его папка, файл подсвечен
        // (владелец, 2026-12-06, вариант «Б»)
        if (throwable is PathIsFileException && !isSearching && throwable.path == currentPath &&
            trailLiveData.replaceFileWithParent()) {
            log.d { "По пути файл — открыта его папка" }
            revealPath = throwable.path
            return
        }
        if (throwable != null && throwable !== reportedError) onListError(throwable, isSearching, directory)
        val isStorageAccessMissing = isStorageAccessMissing(directory)
        val refreshFailure = fileList.refreshFailure?.let {
            FileListUiState.RefreshFailure(
                error = it,
                isSearch = isSearching,
                listTimeMillis = fileList.readTimeMillis ?: System.currentTimeMillis(), // у файлов папки время есть всегда
                isRetrying = isRetryRunning(isSearching),
            )
        }
        // Повтор после ошибки вместо списка: она на экране до ответа. У поиска это не isRereading — его работу показывает
        // «Обновить» на панели, а не RefreshIndicator
        val isRereading = fileList.isRereading || isSearching && fileList.failure != null
        val isRefreshShown = isRefreshOverlayShown && refreshFailure == null
        shownListSource = fileList.source
        updateTopFrame() // в том же обновлении экрана, что и список; до contentViewType
        isSearchListShown = isSearching // до contentViewType
        _uiState.update {
            it.copy(
                content = it.content.withStatus(stateful, isSearching, isRefreshShown, isRereading)
                    .copy(
                        isStorageAccessMissing = isStorageAccessMissing,
                        directory = directory,
                        isSearch = isSearching,
                        viewType = contentViewType(directory),
                    ),
                topBar = it.topBar.copy(isArchiveNameEncodingUnknown = directory.isArchiveNameEncodingUnknown),
                refreshFailure = refreshFailure,
            )
        }
        if (files != null) {
            updateFiles()
        } else {
            // A new directory starts from the top, as the cleared RecyclerView did.
            _uiState.update { it.copy(content = it.content.copy(files = emptyList())) }
            _events.trySend(FileListEvent.ScrollTo(ScrollPosition(0, 0)))
        }
        // Неполные результаты поиска — тоже готовый список: «Назад» возвращает к ним с прокруткой
        if (stateful is Success || isSearching && stateful is Failure && !files.isNullOrEmpty()) {
            // Список из кэша — без пустого «Загрузка…», сброса прокрутки не было: у папки без своей прокрутки — с начала
            val defaultPosition = if (isCachedFileListPending) ScrollPosition(0, 0) else null
            isCachedFileListPending = false
            ((pendingState as? ScrollPosition) ?: defaultPosition)?.let { _events.trySend(FileListEvent.ScrollTo(it)) }
            revealPendingPath()
        }
    }

    // Последняя ошибка, о которой уже сказано: тот же список приходит снова после стопа и при возврате на экран
    private var reportedError: Throwable? = null

    private fun onListError(error: Throwable, isSearching: Boolean, directory: Path) {
        reportedError = error
        log.w(error) {
            val what = if (isSearching) "Поиск" else "Чтение папки"
            // По таким строкам журнала пополняется словарь FileError
            val reason = if (error.toFileError().reason == FileErrorReason.OTHER) " без понятной причины" else ""
            "$what: ошибка$reason, ${directory.toLogString()}"
        }
        // Отмеченных файлов больше нет — нечего и предлагать с ними делать
        if (error is DirectoryNotFoundException) endSelectionForNewList()
    }

    // Was FileListFragment.updateAdapterFileList(), and sorting in the removed FileListAdapter.
    private fun updateFiles() {
        // May be called by sort options before the file list has a value.
        val fileList = _fileList.value
        val allFiles = fileList.stateful.value ?: return
        val directory = fileList.directory ?: currentPath
        // Список другой папки или поиска вместо папки (и наоборот) ещё не на экране: его разложит onFileListChanged, с
        // видом и сортировкой его папки
        if (directory != _uiState.value.content.directory || fileList.isSearch != isSearchListShown) return
        val topBar = _uiState.value.topBar
        val isSearching = isSearchListShown
        val files = if (isSearching) {
            filterSearchFiles(allFiles, topBar.showHiddenFiles, directory, topBar.isSearchDirectoriesFirst)
        } else {
            folderSorter.sort(directory, allFiles, topBar.showHiddenFiles, contentSortOptions(directory))
        }
        if (isSearching != lastIsSearching) {
            lastIsSearching = isSearching
            _events.trySend(FileListEvent.ScrollTo(ScrollPosition(0, 0)))
        }
        _uiState.update { it.copy(content = it.content.copy(files = files)) }
        updateSelectionBar() // "all selected" depends on the files on the screen
    }

    private fun onPickOptionsChanged(pickOptions: PickOptions?) {
        _uiState.update {
            it.copy(
                content = it.content.copy(pickOptions = pickOptions),
                topBar = it.topBar.copy(
                    pickOptions = pickOptions,
                    canSelectMultiple = pickOptions == null || pickOptions.allowMultiple,
                ),
            )
        }
        updateSelectionBar()
        updateBottomBar()
        updateRefreshViews()
    }

    private fun onSelectedFilesChanged(files: FileItemSet) {
        updateSelectionBar()
        // A snapshot: FileItemSet is changed in place.
        val selectedPaths = files.mapTo(mutableSetOf()) { it.path }
        _uiState.update { it.copy(content = it.content.copy(selectedPaths = selectedPaths)) }
    }

    private fun onSelectionModeChanged(selectionMode: Boolean) {
        updateSelectionBar()
        _uiState.update {
            it.copy(
                content = it.content.copy(isSelectionMode = selectionMode),
                topBar = it.topBar.copy(isSelectionMode = selectionMode),
            )
        }
        updateRefreshViews() // «Обновить» появилась на панели или ушла в ⋮
    }

    // The selection island; was FileListFragment.updateOverlayToolbar(). When hidden, the island
    // slides out with its old count and actions.
    private fun updateSelectionBar() {
        if (!isSelectionMode) {
            _uiState.update { it.copy(selectionBar = it.selectionBar.copy(isVisible = false)) }
            return
        }
        val files = selectedFiles
        val pickOptions = pickOptions
        var actions = selectionBarActions(files, pickOptions, currentPath)
        if (isSelectionStartedBySelectAll) {
            actions = actions - FileListSelectionAction.SELECT_ALL
        }
        val selectableFiles = _uiState.value.content.files.filter { isFileSelectable(it, pickOptions) }
        val selectionBar = FileListUiState.SelectionBar(
            isVisible = true,
            isPersistent = isSelectionPersistent,
            count = files.size,
            counts = selectionCounts(files),
            actions = actions,
            isAllSelected = selectableFiles.isNotEmpty() && selectableFiles.all { it in files },
        )
        _uiState.update { it.copy(selectionBar = selectionBar) }
    }

    // Was FileListFragment.updateBottomToolbar(). When hidden, the bar slides out with its old
    // content.
    private fun updateBottomBar() {
        val bottomBar = fileListBottomBar(pickOptions, pasteState, currentPath)
        _uiState.update { it.copy(bottomBar = bottomBar ?: it.bottomBar.copy(isVisible = false)) }
    }

    // The app that asked to pick a file or a directory; null if it doesn't wait for the result.
    private var callingPackage: String? = null

    // The start path and the pick mode from
    // the intent of FileListActivity. launch — как открыто окно: «Назад» в начальной папке и вопрос при выходе.
    // Путь через системную ссылку (/sdcard/…) — по реальному пути (realpath сразу: один раз при открытии окна)
    fun start(intent: Intent, callingPackage: String?, launch: FileListLaunch) {
        if (hasTrail) {
            return
        }
        this.callingPackage = callingPackage
        _uiState.update { it.copy(asksOnExit = launch.asksOnExit) }
        var path = intent.extraPath?.inStorageVolume()
        var pickOptions: PickOptions? = null
        var serverLinkPage: MftlrsPage? = null
        when (val action = intent.action) {
            Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT,
            Intent.ACTION_CREATE_DOCUMENT -> {
                val mode = if (action == Intent.ACTION_CREATE_DOCUMENT) {
                    PickOptions.Mode.CREATE_FILE
                } else {
                    PickOptions.Mode.OPEN_FILE
                }
                val mimeType = intent.type?.asMimeTypeOrNull() ?: MimeType.ANY
                val fileName = if (mode == PickOptions.Mode.CREATE_FILE) {
                    intent.getStringExtra(Intent.EXTRA_TITLE)?.asFileNameOrNull()?.value
                        ?: mimeType.extension?.let { "file.$it" } ?: "file"
                } else {
                    null
                }
                val readOnly = action == Intent.ACTION_GET_CONTENT
                val extraMimeTypes = if (mode == PickOptions.Mode.OPEN_FILE) {
                    intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
                        ?.mapNotNull { it.asMimeTypeOrNull() }?.takeIfNotEmpty()
                } else {
                    null
                }
                val mimeTypes = extraMimeTypes ?: listOf(mimeType)
                val localOnly = intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false)
                val allowMultiple = mode != PickOptions.Mode.CREATE_FILE &&
                    intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
                pickOptions =
                    PickOptions(mode, fileName, readOnly, mimeTypes, localOnly, allowMultiple)
            }
            Intent.ACTION_OPEN_DOCUMENT_TREE -> {
                val localOnly = intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false)
                pickOptions = PickOptions(
                    PickOptions.Mode.OPEN_DIRECTORY, null, false, emptyList(), localOnly, false
                )
            }
            // Цель новой ссылки: файл или папка в хранилище папки ссылки (path)
            FileListActivity.ACTION_PICK_LINK_TARGET ->
                pickOptions = PickOptions(
                    PickOptions.Mode.OPEN_ANY, null, true, listOf(MimeType.ANY), false, false,
                    sameStorageAs = path,
                )
            FileListActivity.ACTION_VIEW_DOWNLOADS -> path = downloadsPath
            else -> {
                // Ссылка на сервер (smb://, sftp://…): сервер есть — путь из ссылки на нём (файл — его папка, см.
                // onFileListChanged), нет — папка по умолчанию и форма добавления в панели мест
                val serverLink = if (action == Intent.ACTION_VIEW) intent.dataString?.let { parseServerLink(it) } else null
                if (serverLink != null) {
                    path = findServerLinkPath(serverLink, Settings.STORAGES.valueCompat)
                    if (path == null) serverLinkPage = serverLink.createFormPage()
                } else if (path != null) {
                    val mimeType = intent.type?.asMimeTypeOrNull()
                    if (mimeType != null && path.isArchiveFile(mimeType)) {
                        path = path.createArchiveRootPath()
                    }
                }
            }
        }
        // Выбор, ответа на который никто не ждёт (ошибка вызвавшего или «открыть любой файловый менеджер»): выбранное
        // не передать — обычный просмотр
        if (pickOptions != null && launch != FileListLaunch.PICK) {
            pickOptions = null
            sendEvent(FileListEvent.ShowToast(R.string.file_list_pick_without_result))
        }
        // Выбор для другого приложения: его подсказка (по настройке; подсказан файл — его папка, файл подсвечен),
        // последняя папка выбора, «Папка по умолчанию» (decisions.md, «Стартовая папка выбора…»)
        var revealFile: Path? = null
        if (path == null && pickOptions != null) {
            val pickStart = if (Settings.PICK_START_DIRECTORY.valueCompat == PickStartDirectory.SUGGESTED) {
                intent.getParcelableExtraSafe<Uri>(DocumentsContractCompat.EXTRA_INITIAL_URI)?.toPickStartOrNull()
            } else {
                null
            }
            path = pickStart?.directory ?: LastPickDirectories.get(callingPackage, pickOptions.mode)
            revealFile = pickStart?.revealFile
        }
        if (path == null) {
            path = Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat
        }
        trailLiveData.resetTo(path.inStorageVolume(), launch.exitsAtStart)
        revealPath = revealFile
        serverLinkPage?.let { navigationStack.open(it) }
        if (pickOptions != null) {
            this.pickOptions = pickOptions
            if (pickOptions.allowMultiple) {
                startSelectionMode() // isSelectionPersistent
            }
        }
    }

    // Идёт выделение или открыто окно (форма, «Создать»…): закрыть это окно без вопроса — потерять начатое
    // (SeparateWindows)
    val isBusy: Boolean
        get() = isSelectionMode || windowStack.isOpen || viewSortStack.isOpen || permissionStack.isOpen ||
            navigationStack.entries.value.size > 1

    private var searchJob: Job? = null

    // The selection lives in one list: opening and closing the search end it, as going to
    // another directory does (see endSelectionForNewList()).
    fun expandSearch() {
        log.d { "Поле поиска открыто" }
        endSelectionForNewList()
        _uiState.update { it.copy(topBar = it.topBar.copy(isSearchFocusRequested = true)) }
        isSearchViewExpanded = true
        debounceSearch()
    }

    fun collapseSearch() {
        if (!isSearchViewExpanded) {
            return
        }
        log.d { "Поле поиска закрыто" }
        endSelectionForNewList()
        cancelSearchDelay()
        changeListSource { // были результаты — поле закроется вместе со списком папки
            isSearchViewExpanded = false
            stopSearching()
        }
        // Запрос не переживает закрытия: открыли снова — пустое поле и список папки, а не прежний запрос, который
        // дописывается и сам ищет через секунду (владелец, 2026-12-15). «Назад» к результатам берёт запрос из прыжка
        searchViewQuery = ""
        updateRefreshViews()
    }

    fun onSearchQueryChange(query: String) {
        searchViewQuery = query
        if (query.isEmpty()) {
            // Стёрли запрос — сразу список папки, без секунды ожидания: что в поле, то и под ним (владелец, 2026-12-14)
            cancelSearchDelay()
            stopSearchingInField()
            updateRefreshViews()
            return
        }
        debounceSearch()
    }

    fun onSearchSubmit(query: String) {
        cancelSearchDelay()
        // Пустой запрос — не поиск: пустая строка есть в любом имени, искались бы все файлы папки
        if (query.isEmpty()) {
            stopSearchingInField()
            updateRefreshViews()
            return
        }
        search(query)
    }

    // Поле открыто, запроса нет — под ним список папки, как при открытии поиска. Отметки результатов в список папки не
    // переходят (endSelectionForNewList)
    private fun stopSearchingInField() {
        if (!searchState.isSearching) return
        endSelectionForNewList()
        stopSearching()
    }

    // Was DebouncedRunnable: searches a second after the last change of the query. Крутилка на кнопке — сразу, пока
    // ждём (updateRefreshViews)
    private fun debounceSearch() {
        cancelSearchDelay()
        if (searchViewQuery.isEmpty()) {
            updateRefreshViews()
            return
        }
        val job = viewModelScope.launch {
            delay(SEARCH_DELAY_MILLIS)
            if (!isSearchViewExpanded) {
                return@launch
            }
            val query = searchViewQuery
            if (query.isEmpty()) {
                return@launch
            }
            search(query)
        }
        searchJob = job
        job.invokeOnCompletion { if (searchJob === job) updateRefreshViews() }
        updateRefreshViews()
    }

    // Ожидание секунды после ввода отменено: крутилку решает тот, кто отменил, — без лишнего «снята» перед новым
    // ожиданием или поиском (отмена на главном потоке завершает задачу сразу)
    private fun cancelSearchDelay() {
        val job = searchJob ?: return
        searchJob = null
        job.cancel()
    }

    internal fun onTopBarAction(action: FileListTopBarAction) {
        when (action) {
            FileListTopBarAction.VIEW_LIST -> selectViewType(FileViewType.LIST)
            FileListTopBarAction.VIEW_GRID -> selectViewType(FileViewType.GRID)
            FileListTopBarAction.SORT_BY_NAME -> setSortBy(By.NAME)
            FileListTopBarAction.SORT_BY_TYPE -> setSortBy(By.TYPE)
            FileListTopBarAction.SORT_BY_SIZE -> setSortBy(By.SIZE)
            FileListTopBarAction.SORT_BY_LAST_MODIFIED -> setSortBy(By.LAST_MODIFIED)
            FileListTopBarAction.SORT_ORDER_ASCENDING ->
                setSortOrder(
                    if (sortOptions.order != Order.ASCENDING) Order.ASCENDING else Order.DESCENDING
                )
            FileListTopBarAction.SORT_DIRECTORIES_FIRST -> toggleDirectoriesFirst()
            FileListTopBarAction.VIEW_SORT_PATH_SPECIFIC -> toggleViewSortPathSpecific()
            FileListTopBarAction.NEW_TASK -> sendEvent(FileListEvent.OpenInNewTask(currentPath))
            FileListTopBarAction.NAVIGATE_TO -> windowStack.reset(NavigateToPage(currentPath))
            FileListTopBarAction.REFRESH -> refresh()
            FileListTopBarAction.STOP_REFRESH -> stopRefresh()
            FileListTopBarAction.SELECT ->
                if (isSelectionMode) stopSelectionMode() else startSelectionMode()
            FileListTopBarAction.SHOW_HIDDEN_FILES ->
                Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(
                    !Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
                )
            FileListTopBarAction.COPY_PATH -> copyPathToClipboard(currentPath)
            FileListTopBarAction.OPEN_IN_TERMUX -> {
                val path = currentPath
                if (path.isLinuxPath) {
                    sendEvent(FileListEvent.OpenInTermux(path))
                }
            }
            FileListTopBarAction.ARCHIVE_NAME_ENCODING -> {
                val path = currentPath
                if (path.isArchivePath) windowStack.reset(ArchiveNameEncodingPage(path))
            }
            FileListTopBarAction.ADD_BOOKMARK -> addBookmark(currentPath)
        }
    }

    // Alphabetic shortcuts; a hidden or disabled item doesn't react.
    fun onKeyShortcut(keyCode: Int): Boolean {
        val state = _uiState.value
        val bottomBar = state.bottomBar
        if (bottomBar.isVisible && keyCode == KeyEvent.KEYCODE_V && bottomBar.isActionEnabled) {
            val action = bottomBar.action
            if (action == FileListBottomBarAction.PASTE ||
                action == FileListBottomBarAction.EXTRACT_HERE) {
                pasteFiles(currentPath)
                return true
            }
        }
        if (state.selectionBar.isVisible) {
            val selectionAction = state.selectionBar.actions.firstOrNull {
                when (keyCode) {
                    KeyEvent.KEYCODE_X -> it == FileListSelectionAction.CUT
                    KeyEvent.KEYCODE_C -> it == FileListSelectionAction.COPY
                    else -> false
                }
            }
            if (selectionAction != null) {
                onSelectionAction(selectionAction)
                return true
            }
        }
        // Ctrl+A selects all, out of the selection mode too; when all are selected, nothing.
        if (keyCode == KeyEvent.KEYCODE_A) {
            if (!state.topBar.canSelectMultiple) {
                return false
            }
            if (isSelectionMode) {
                if (!state.selectionBar.isAllSelected) {
                    selectAllFilesSavingSelection()
                }
            } else {
                startSelectionModeBySelectAll()
            }
            return true
        }
        val action = when (keyCode) {
            KeyEvent.KEYCODE_L -> FileListTopBarAction.NAVIGATE_TO.takeIf { state.topBar.canNavigateTo }
            KeyEvent.KEYCODE_R -> FileListTopBarAction.REFRESH
            KeyEvent.KEYCODE_H -> FileListTopBarAction.SHOW_HIDDEN_FILES
            else -> null
        } ?: return false
        onTopBarAction(action)
        return true
    }

    internal fun onSelectionAction(action: FileListSelectionAction) {
        val files = selectedFiles
        when (action) {
            FileListSelectionAction.OPEN -> pickFiles(files)
            FileListSelectionAction.CREATE -> confirmReplaceFile(files.single())
            FileListSelectionAction.CUT -> cutFiles(files)
            FileListSelectionAction.COPY -> copyFiles(files)
            FileListSelectionAction.DELETE -> confirmDeleteFiles(files.toFileItemSet())
            FileListSelectionAction.EXTRACT -> extractFiles(files)
            FileListSelectionAction.ARCHIVE -> openCreateArchive(files.toFileItemSet())
            FileListSelectionAction.SHARE -> shareFiles(files)
            FileListSelectionAction.SELECT_ALL -> toggleSelectAll()
            FileListSelectionAction.CREATE_LINK -> linkFiles(files)
        }
    }

    fun onBottomBarClose() {
        if (pickOptions != null) {
            sendEvent(FileListEvent.Finish)
        } else {
            clearPasteState()
        }
    }

    // fileName is the text of the file name field, for CREATE.
    internal fun onBottomBarAction(action: FileListBottomBarAction, fileName: String) {
        when (action) {
            FileListBottomBarAction.OPEN ->
                if (_uiState.value.bottomBar.isActionEnabled) pick(linkedSetOf(currentPath))
            FileListBottomBarAction.CREATE -> {
                if (fileName.isEmpty()) {
                    sendEvent(FileListEvent.ShowToast(R.string.file_list_create_file_name_error_empty))
                } else if (fileName.asFileNameOrNull() == null) {
                    sendEvent(
                        FileListEvent.ShowToast(R.string.file_list_create_file_name_error_invalid)
                    )
                } else {
                    val file = getFileWithName(fileName)
                    if (file != null) {
                        confirmReplaceFile(file, false)
                    } else {
                        pick(linkedSetOf(currentPath.resolve(fileName)))
                    }
                }
            }
            FileListBottomBarAction.PASTE, FileListBottomBarAction.EXTRACT_HERE ->
                pasteFiles(currentPath)
            // Окно: абсолютная или относительная, имя — при одной цели. Цели окно берёт из буфера само
            FileListBottomBarAction.CREATE_LINKS ->
                if (pasteState.files.isNotEmpty()) {
                    windowStack.reset(CreateLinksPage(currentPath, pasteState.files.size))
                }
        }
    }

    // «+»: выбор «Файл / Папка / Ссылка»; при выборе папки и сохранении для другого приложения — сразу «Новая папка».
    // Каждое открытие — новые записи стека: поля пустые, результат прежнего открытия не принимается
    internal fun openCreate(directoryOnly: Boolean) {
        windowStack.reset(if (directoryOnly) CreateNamePage(isDirectory = true) else CreatePage(currentPath))
    }

    internal fun openViewSort() {
        viewSortOpening = ViewSortOpening(currentPath, viewSortDefaults())
        viewSortStack.reset(ViewSortPage)
    }

    // The name of a single link: empty — the button is disabled without a message.
    internal fun checkSymbolicLinkName(name: String): NameInput =
        checkFileName(name, null) { getFileWithName(it) != null }

    override fun openFile(file: FileItem) {
        val pickOptions = pickOptions
        if (pickOptions != null) {
            if (file.attributes.isDirectory) {
                openDirectory(file.path)
            } else {
                when (pickOptions.mode) {
                    PickOptions.Mode.OPEN_FILE -> pickFiles(fileItemSetOf(file))
                    PickOptions.Mode.CREATE_FILE -> confirmReplaceFile(file)
                    PickOptions.Mode.OPEN_DIRECTORY -> {}
                    PickOptions.Mode.OPEN_ANY ->
                        if (isFileSelectable(file, pickOptions)) pickFiles(fileItemSetOf(file))
                }
            }
            return
        }
        if (file.isBrokenSymbolicLink) { // вместо системного «Открыть с» для inode/symlink
            windowStack.reset(BrokenLinkPage(file))
            return
        }
        if (file.isSymbolicLinkTargetAccessDenied) { // цель есть, но не прочитать: открыть нечего
            windowStack.reset(LinkAccessDeniedPage(file))
            return
        }
        if (file.mimeType.isApk) {
            openApk(file)
            return
        }
        if (file.isListable) {
            openDirectory(file.listablePath)
            return
        }
        if (file.mimeType == MimeType.GENERIC) {
            openUnknownFile(file)
            return
        }
        openFileWithIntent(file, false)
    }

    // Тип неизвестен: вместо системного выбора из почти всех приложений — «Открыть как…». Приложение для таких файлов уже
    // выбрано («Всегда») или оно одно — сразу в нём (владелец)
    private fun openUnknownFile(file: FileItem) {
        val path = file.path
        val uri = path.fileProviderUri
        if (opensWithoutAsking(uri, file.mimeType)) {
            openFileAs(path, uri, file.mimeType, withChooser = false)
        } else {
            windowStack.reset(OpenAsPage(path, uri))
        }
    }

    private fun opensWithoutAsking(uri: Uri, mimeType: MimeType): Boolean {
        val startMillis = SystemClock.uptimeMillis()
        val result = application.opensWithoutAsking(uri.createViewIntent(mimeType))
        log.d { "Приложение для ${mimeType.value} выбрано: $result, ${SystemClock.uptimeMillis() - startMillis} мс" }
        return result
    }

    private fun openApk(file: FileItem) {
        if (!file.isListable) {
            installApk(file)
            return
        }
        when (Settings.OPEN_APK_DEFAULT_ACTION.valueCompat) {
            OpenApkDefaultAction.INSTALL -> installApk(file)
            OpenApkDefaultAction.VIEW -> viewApk(file)
            OpenApkDefaultAction.ASK -> windowStack.reset(OpenApkPage(file))
        }
    }

    fun installApk(file: FileItem) {
        val path = file.path
        val uri = path.installPackageUriOrNull()
        if (uri != null) {
            sendEvent(FileListEvent.InstallApk(uri))
        } else {
            FileJobService.installApk(path, application, windowTaskId)
        }
    }

    fun viewApk(file: FileItem) {
        openDirectory(file.listablePath)
    }

    override fun openFileWith(file: FileItem) {
        openFileWithIntent(file, true)
    }

    private fun openFileWithIntent(file: FileItem, withChooser: Boolean) {
        val path = file.path
        if (path.isArchivePath) {
            FileJobService.open(path, file.mimeType, withChooser, application, windowTaskId)
        } else {
            // The image viewer needs the ordered list on the screen.
            sendEvent(FileListEvent.ViewFile(file, withChooser, _uiState.value.content.files))
        }
    }

    override fun openFileAs(file: FileItem) {
        windowStack.reset(OpenAsPage(file.path, uri = null))
    }

    // Тип выбран на OpenAsPage: дальше — системный список приложений. «Любой файл» — без createChooser: только в обычном
    // выборе Android есть «Всегда». Уже выбрано — всё равно со списком: за другим приложением сюда и пришли
    fun openFileAs(path: Path, uri: Uri?, mimeType: MimeType) {
        val viewUri = uri ?: path.fileProviderUri
        val withChooser = mimeType != MimeType.ANY || opensWithoutAsking(viewUri, mimeType)
        openFileAs(path, viewUri, mimeType, withChooser)
    }

    private fun openFileAs(path: Path, uri: Uri, mimeType: MimeType, withChooser: Boolean) {
        if (path.isArchivePath) {
            FileJobService.open(path, mimeType, withChooser, application, windowTaskId)
        } else {
            sendEvent(FileListEvent.ViewFileAs(path, uri, mimeType, withChooser))
        }
    }

    // Файл открыть нечем — «Открыть как…» с этой причиной. false — на экране уже другое окно (файл из архива
    // распаковался, пока оно открыто): не трогаем
    fun askTypeWithoutApp(path: Path, uri: Uri): Boolean {
        log.d { "Нечем открыть ${path.toLogString()}" }
        if (windowStack.isOpen) return false
        windowStack.reset(OpenAsPage(path, uri, hasApp = false))
        return true
    }

    override fun cutFile(file: FileItem) {
        cutFiles(fileItemSetOf(file))
    }

    override fun copyFile(file: FileItem) {
        copyFiles(fileItemSetOf(file))
    }

    override fun createSymbolicLinkTo(file: FileItem) {
        linkFiles(fileItemSetOf(file))
    }

    override fun confirmDeleteFile(file: FileItem) {
        confirmDeleteFiles(fileItemSetOf(file))
    }

    // Files of DeletePage: a FileItemSet doesn't go into the Parcel of the page.
    internal var filesToDelete: FileItemSet = fileItemSetOf()
        private set

    private fun confirmDeleteFiles(files: FileItemSet) {
        filesToDelete = files
        windowStack.reset(DeletePage)
    }

    override fun showRenameFileDialog(file: FileItem) {
        windowStack.reset(RenamePage(file))
    }

    override fun extractFile(file: FileItem) {
        copyFile(file.createDummyArchiveRoot())
    }

    override fun showCreateArchiveDialog(file: FileItem) {
        openCreateArchive(fileItemSetOf(file))
    }

    // Files of CreateArchivePage: a FileItemSet doesn't go into the Parcel of the page.
    internal var archiveFiles: FileItemSet = fileItemSetOf()
        private set

    private fun openCreateArchive(files: FileItemSet) {
        archiveFiles = files
        windowStack.reset(CreateArchivePage)
    }

    override fun shareFile(file: FileItem) {
        share(file.path, file.mimeType)
    }

    // Рабочая ссылка — выбор «путь ссылки / путь цели»; цель уже известна, без обращения к ФС
    override fun copyPath(file: FileItem) {
        val page = copyPathPage(file)
        if (page != null) windowStack.reset(page) else copyPathToClipboard(file.path)
    }

    fun copyPathToClipboard(path: Path) {
        sendEvent(FileListEvent.CopyPath(path))
    }

    override fun addBookmark(file: FileItem) {
        addBookmark(file.path)
    }

    override fun createShortcut(file: FileItem) {
        windowStack.reset(CreateShortcutPage(file))
    }

    override fun showPropertiesDialog(file: FileItem) {
        windowStack.reset(FilePropertiesPage(file.path, file, isFileFresh = true))
    }

    // «Свойства» крошки — окно сразу: строка папки есть в списке её родителя (открытая папка или кэш крошек) — с ней,
    // окно перечитает её тихо; нет — окно по пути, папка читается в нём (на сервере — запрос, секунды)
    fun showPropertiesDialog(path: Path) {
        val file = cachedFileItem(path)
        log.d { "Свойства крошки: ${if (file != null) "строка из кэша" else "по пути"}" }
        windowStack.reset(FilePropertiesPage(path, file, isFileFresh = false))
    }

    // ✕ операции на островке: идущую — на паузу и спросить; кончившуюся убрать, без вопроса (удаление, открытие из
    // архива) — остановить сразу. У неотправленной копии вместо ✕ — «Удалить копию»: спросить
    fun onJobClose(id: Int) {
        val unsentCopy = FileJobProgresses.findUnsent(id)
        if (unsentCopy != null) {
            windowStack.reset(DeleteUnsentCopyPage(id, unsentCopy.fileName, unsentCopy.isIncomplete))
            return
        }
        val question = FileJobProgresses.findRunning(id)?.stopQuestion
        if (question != null) {
            FileJobService.pauseJob(id)
            windowStack.reset(StopJobPage(id, question.kind))
        } else {
            FileJobService.cancelJob(id)
        }
    }

    // Окно у ✕ закрыли («Продолжить», «Назад») — операция идёт дальше (остановленной уже нет). Пропал сам экран (mftlrs
    // убрали из недавних) — это не ответ: она остаётся на паузе
    private suspend fun resumeJobOnWindowClose() {
        var askedJobId: Int? = null
        windowStack.entries.collect { entries ->
            val jobId = (entries.lastOrNull()?.page as? StopJobPage)?.jobId
            askedJobId?.let { if (it != jobId) FileJobService.resumeJob(it) }
            askedJobId = jobId
        }
    }

    private fun cachedFileItem(path: Path): FileItem? {
        val parent = path.parent ?: return null
        val fileList = _fileList.value
        val files = fileList.stateful.value?.takeIf { fileList.directory == parent && !fileList.isSearch }
            ?: folderCache.get(parent)
        return files?.find { it.path == path }
    }

    // Results of the pages in windowStack. The question pages close the window themselves; the
    // name pages get the error for the field, or null — then the page closes the window.

    fun replaceFile(file: FileItem) {
        pickFiles(fileItemSetOf(file))
    }

    fun deleteFiles(files: FileItemSet) {
        FileJobService.delete(makePathListForJob(files), application, windowTaskId)
        sendEvent(FileListEvent.FileJobStarted)
        deselectAfterAction(files)
    }

    // Result of CreateNamePage: the error for the field, or null when created — the page closes the window.
    fun onCreateOk(text: String, isDirectory: Boolean): Int? =
        onFileNameOk(text, null) {
            FileJobService.create(currentPath.resolve(it), isDirectory, application, windowTaskId)
        }

    fun onRenameFileOk(file: FileItem, text: String): Int? =
        onFileNameOk(text, file.name) {
            FileJobService.rename(file.path, it, application, windowTaskId)
            selectFile(file, false)
        }

    // The extension of the type is added to the name; the password only for ZIP.
    internal fun onCreateArchiveOk(
        files: FileItemSet,
        text: String,
        type: CreateArchiveType,
        password: String,
    ): Int? =
        onFileNameOk("${text.trim()}.${type.extension}", null) {
            val archiveFile = currentPath.resolve(it)
            val archivePassword = if (type.isPasswordSupported) password.takeIfNotEmpty() else null
            FileJobService.archive(
                makePathListForJob(files), archiveFile, type.format, type.filter, archivePassword,
                application, windowTaskId
            )
            sendEvent(FileListEvent.FileJobStarted)
            deselectAfterAction(files)
        }

    fun onNavigateToPathOk(initialPath: Path, text: String): Int? =
        onNameInput(checkPathName(text.trim(), initialPath.toUserFriendlyString())) {
            jumpTo(it.toPathOrNull()!!)
        }

    internal var createArchiveType: CreateArchiveType
        get() = CreateArchiveType.ofSettingId(Settings.CREATE_ARCHIVE_TYPE.valueCompat)
        set(value) {
            Settings.CREATE_ARCHIVE_TYPE.putValue(value.settingId)
        }

    private fun onFileNameOk(name: String, initialName: String?, onValid: (String) -> Unit): Int? =
        onNameInput(checkFileName(name.trim(), initialName) { getFileWithName(it) != null }, onValid)

    private fun onNameInput(input: NameInput, onValid: (String) -> Unit): Int? {
        when (input) {
            NameInput.Unchanged -> {}
            is NameInput.Invalid -> return input.errorRes
            is NameInput.Valid -> onValid(input.name)
        }
        return null
    }

    // Объяснение, ответа на которое ждём; null — окна нет или ответ уже отправлен
    private var pendingPermissionRationale: PermissionRationale? = null

    internal fun showPermissionRationale(rationale: PermissionRationale) {
        pendingPermissionRationale = rationale
        permissionStack.reset(PermissionRationalePage(rationale))
    }

    // Кнопки PermissionRationalePage. Ответ — один раз: окно закрывается следом и отказа уже не пошлёт
    internal fun onPermissionRationaleResult(rationale: PermissionRationale, shouldRequest: Boolean) {
        if (pendingPermissionRationale != rationale) return
        pendingPermissionRationale = null
        sendEvent(FileListEvent.PermissionRationaleResult(rationale, shouldRequest))
        permissionStack.close()
    }

    // Окно закрыто без ответа («Назад») — отказ
    private suspend fun observePermissionStack() {
        permissionStack.entries.collect { entries ->
            val rationale = pendingPermissionRationale
            if (entries.isEmpty() && rationale != null) {
                onPermissionRationaleResult(rationale, false)
            }
        }
    }

    internal fun requestAllFilesAccess() {
        sendEvent(FileListEvent.RequestAllFilesAccess)
    }

    // Нет «Доступа ко всем файлам», а папка — на томе хранилища (общая память, SD, USB)
    private fun isStorageAccessMissing(path: Path): Boolean {
        if (Environment.isExternalStorageManager() || !path.isLinuxPath) return false
        val file = path.toFile()
        return StorageVolumeListLiveData.valueCompat.any { file.startsWith(it.pathFileCompat) }
    }

    // Права выдали в системе (возврат на экран): список перечитать
    internal fun onStorageAccessMaybeChanged() {
        if (_uiState.value.content.isStorageAccessMissing && Environment.isExternalStorageManager()) {
            reload()
        }
    }

    fun getFileWithName(name: String): FileItem? {
        val fileListData = fileListStateful
        if (fileListData !is Success) {
            return null
        }
        return fileListData.value.find { it.name == name }
    }

    private fun confirmReplaceFile(file: FileItem, setFileName: Boolean = true) {
        if (setFileName) {
            sendEvent(FileListEvent.SetCreateFileName(file.name))
        }
        windowStack.reset(ReplacePage(file))
    }

    private fun pickFiles(files: FileItemSet) {
        pick(files.mapTo(linkedSetOf()) { it.path })
    }

    // The directory is remembered on a successful pick only: a cancel doesn't overwrite it. The link target is
    // picked by this app itself and starts in the directory of the link.
    private fun pick(paths: LinkedHashSet<Path>) {
        val pickOptions = pickOptions!!
        if (pickOptions.mode != PickOptions.Mode.OPEN_ANY) {
            LastPickDirectories.put(callingPackage, pickOptions.mode, currentPath)
        }
        sendEvent(FileListEvent.Pick(paths, pickOptions))
    }

    private fun cutFiles(files: FileItemSet) {
        addToPasteState(PasteMode.MOVE, files)
        deselectAfterAction(files)
    }

    private fun copyFiles(files: FileItemSet) {
        addToPasteState(PasteMode.COPY, files)
        deselectAfterAction(files)
    }

    // Targets of new links: the panel "Links: N", then "Create links here" in another directory.
    private fun linkFiles(files: FileItemSet) {
        addToPasteState(PasteMode.LINK, files)
        deselectAfterAction(files)
    }

    private fun extractFiles(files: FileItemSet) {
        copyFiles(files.mapTo(fileItemSetOf()) { it.createDummyArchiveRoot() })
        deselectAfterAction(files)
    }

    private fun shareFiles(files: FileItemSet) {
        sendEvent(FileListEvent.Share(files.map { it.path }, files.map { it.mimeType }))
        deselectAfterAction(files)
    }

    private fun share(path: Path, mimeType: MimeType) {
        sendEvent(FileListEvent.Share(listOf(path), listOf(mimeType)))
    }

    // "Select all" in the island is a toggle: the second press, while all are still selected,
    // brings back the selection from before the first one.
    private var selectAllSnapshot: FileItemSet? = null

    // The mode was started by "Select all" (Ctrl+A): the island has no
    // "Select all" until the mode ends; the selection button on the top bar returns it as it was.
    private var isSelectionStartedBySelectAll = false

    private fun startSelectionModeBySelectAll() {
        isSelectionStartedBySelectAll = true
        startSelectionMode() // also in an empty directory
        selectAllFiles()
    }

    private fun selectAllFilesSavingSelection() {
        selectAllSnapshot = selectedFiles.toFileItemSet()
        selectAllFiles()
    }

    private fun toggleSelectAll() {
        if (!_uiState.value.selectionBar.isAllSelected) {
            selectAllFilesSavingSelection()
            return
        }
        val snapshot = selectAllSnapshot ?: fileItemSetOf() // all were selected one by one
        selectAllSnapshot = null
        replaceSelectedFiles(snapshot)
    }

    // The same check as the filter of the list; the snapshot of "Select all" loses them too.
    private fun deselectHiddenFiles() {
        val searchDirectory = searchDirectory
        selectAllSnapshot = selectAllSnapshot
            ?.filterTo(fileItemSetOf()) { !isFileHidden(it, searchDirectory) }
        val hiddenFiles = selectedFiles.filterTo(fileItemSetOf()) { isFileHidden(it, searchDirectory) }
        if (hiddenFiles.isNotEmpty()) {
            selectFiles(hiddenFiles, false)
        }
    }

    private fun selectAllFiles() {
        val pickOptions = pickOptions
        val files = _uiState.value.content.files
            .filterTo(fileItemSetOf()) { isFileSelectable(it, pickOptions) }
        selectFiles(files, true)
    }

    // Nothing to paste: a second tap or Ctrl+V while the bar is sliding out.
    private fun pasteFiles(targetDirectory: Path) {
        val pasteState = pasteState
        if (pasteState.files.isEmpty()) {
            return
        }
        val sources = makePathListForJob(pasteState.files)
        if (pasteState.mode == PasteMode.COPY) {
            FileJobService.copy(sources, targetDirectory, application, windowTaskId)
        } else {
            FileJobService.move(sources, targetDirectory, application, windowTaskId)
        }
        sendEvent(FileListEvent.FileJobStarted)
        clearPasteState()
    }

    private fun addBookmark(path: Path) {
        val existing = BookmarkDirectories.findByPath(path)
        if (existing != null) {
            sendEvent(FileListEvent.ShowBookmarkExists(existing))
        } else {
            windowStack.reset(AddBookmarkPage(path, hasToast = true))
        }
    }

    // Without the paths inside another selected directory: it takes them along.
    private fun makePathListForJob(files: FileItemSet): List<Path> =
        files.pathsWithoutNested()
            .map { it.toUri() to it } // the URI is built every time: once per path, not in every comparison
            .sortedBy { (uri, _) -> uri }
            .map { (_, path) -> path }

    // A copy for a dialog: the selection is changed in place.
    private fun FileItemSet.toFileItemSet(): FileItemSet = FileItemSet().apply { addAll(this@toFileItemSet) }

    private fun sendEvent(event: FileListEvent) {
        _events.trySend(event)
    }

    companion object {
        private val _pasteStateLiveData = MutableLiveData(PasteState())

        private const val SEARCH_DELAY_MILLIS = 1000L

        private const val HIGHLIGHT_MILLIS = 1500L // подсветка файла после «Перейти к цели»

        private const val SPACE_READ_INTERVAL_MILLIS = 60_000L
        private const val SPACE_TIMEOUT_MILLIS = 10_000L // как на странице хранилища

        // Сколько держать прежний список при переходе без сдвига. Замер Samsung (debug, 2026-12-17): папки до 50 файлов
        // читаются 14–51 мс, 500 файлов — 150–220 (testing.md); владелец: начать со 150, подобрать на Infinix
        private const val FOLDER_LOADING_HOLD_MILLIS = 150L

        // Как FolderTransitionState: переход так и не случился (открылся файл) — объявление сдвига устарело
        private const val ANIMATED_TRANSITION_TIMEOUT_MILLIS = 1000L
    }
}

// The main screen state; each part goes to its own composable.
internal data class FileListUiState(
    val content: Content = Content(),
    val topBar: TopBar = TopBar(),
    val breadcrumbs: BreadcrumbData? = null, // крошки списка на экране: меняются вместе со списком (updateTopFrame)
    val selectionBar: SelectionBar = SelectionBar(),
    val bottomBar: BottomBar = BottomBar(),
    val isNavigationOpen: Boolean = false, // the modal navigation drawer
    val asksOnExit: Boolean = true, // «Назад» при выходе — по настройке (FileListLaunch.asksOnExit), иначе — системе
    // Прежний список держится, пока читается новая папка (переход без сдвига): касания списка не принимаются — второй
    // тап открыл бы папку прежней
    val isListHeld: Boolean = false,
    val refreshFailure: RefreshFailure? = null, // отметка «Список не обновлён» или «Найдено не всё» на островке
    val closedFolderState: ClosedFolderState = ClosedFolderState(), // метка «Shizuku» или «Root» в ряду крошек
) {
    // Перечитать папку не вышло, на экране прежний список; у поиска — он оборвался, на экране то, что успели найти.
    // Держится, пока список не обновится (поиск не пройдёт до конца) или из папки (поиска) не уйдут
    data class RefreshFailure(
        val error: Throwable,
        val isSearch: Boolean,
        val listTimeMillis: Long, // когда прочитан список на экране, по часам; у поиска не показывается
        val isRetrying: Boolean = false,
    )

    data class Content(
        val files: List<FileItem> = emptyList(), // filtered and sorted
        val isRefreshing: Boolean = false, // кружок обновления готового списка папки (у поиска — крутилка на панели)
        val isLoading: Boolean = false, // loading without files
        val error: Throwable? = null, // вместо списка: показать нечего
        val isEmpty: Boolean = false,
        val viewType: FileViewType = FileViewType.LIST,
        val isSelectionMode: Boolean = false, // checkboxes on the items
        val selectedPaths: Set<Path> = emptySet(),
        val pickOptions: PickOptions? = null,
        val nameEllipsize: TextUtils.TruncateAt = TextUtils.TruncateAt.END,
        val highlightedPath: Path? = null, // briefly highlighted after "go to target" of a link
        // Папка в общей памяти, SD или USB, а «Доступа ко всем файлам» нет: вместо списка — «Нет доступа к файлам»
        val isStorageAccessMissing: Boolean = false,
        val directory: Path? = null, // чей список: смена — сдвиг экрана (FileListFolderTransition)
        val isSearch: Boolean = false, // список — результаты поиска в directory (журнал: рассинхрон с панелью)
    )

    data class TopBar(
        val pickOptions: PickOptions? = null, // the title depends on it
        // Место хранилища под заголовком; hasStorageSpace — хранилище его сообщает: строка держится и до ответа,
        // заголовок не прыгает
        val hasStorageSpace: Boolean = false,
        val storageSpace: StorageSpace? = null,
        val isSearchExpanded: Boolean = false, // поле на экране — вместе со списком; на деле — isSearchViewExpanded
        val searchQuery: String = "", // the initial text of the search field
        // Крутится «Обновить» на панели (isRefreshInTopBar): поиск ждёт секунду или идёт, перечитывается папка; тап — стоп
        val isRefreshRunning: Boolean = false,
        // Фокус и клавиатура в поле при раскрытии; при возврате из прыжка к результатам — нет
        val isSearchFocusRequested: Boolean = true,
        val viewType: FileViewType = FileViewType.LIST, // of the search results in the search
        val sortOptions: FileSortOptions = FileSortOptions(By.NAME, Order.ASCENDING, true),
        val isSearchDirectoriesFirst: Boolean = false,
        val isViewSortPathSpecific: Boolean = false,
        val canSelectMultiple: Boolean = true, // the selection button and Ctrl+A
        val isSelectionMode: Boolean = false, // the selection button is checked
        val showHiddenFiles: Boolean = false,
        val isLinuxPath: Boolean = false, // "Open in terminal" in the menu
        val isArchiveNameEncodingUnknown: Boolean = false, // «Кодировка имён…» в меню
    ) {
        // Going to another directory would drop the selection and the search results. When picking for another app,
        // the last pick directory is opened instead.
        val canNavigateTo: Boolean
            get() = pickOptions == null && !isSelectionMode && !isSearchExpanded

        // «Обновить» на панели вместо ⋮ — работу показывает она (крутится), а не список: «потянуть вниз» не ждёт,
        // кружка поверх списка нет (владелец, 2026-12-17)
        val isRefreshInTopBar: Boolean
            get() = isSelectionMode || isSearchExpanded || pickOptions != null
    }

    // The selection island; isVisible is the selection mode, the island shows with nothing
    // selected too.
    data class SelectionBar(
        val isVisible: Boolean = false,
        // Picking several files for another app: the mode is always on, Back doesn't end it.
        val isPersistent: Boolean = false,
        val count: Int = 0,
        val counts: SelectionCounts = SelectionCounts(), // the label of the island
        val actions: List<FileListSelectionAction> = emptyList(),
        val isAllSelected: Boolean = false, // "Select all" is checked
    )

    data class BottomBar(
        val isVisible: Boolean = false,
        val title: BottomBarTitle = BottomBarTitle.FileName,
        val action: FileListBottomBarAction = FileListBottomBarAction.PASTE,
        val isActionEnabled: Boolean = true,
        @StringRes val hintRes: Int? = null, // under the title: why the action is disabled
    )

    sealed interface BottomBarTitle {
        data object FileName : BottomBarTitle // the file name field instead of the title

        data class OpenDirectory(val path: Path) : BottomBarTitle

        // "Copying: a.txt and 2 more": what is in the buffer, by the name of the first file
        data class Paste(@StringRes val formatRes: Int, val firstName: String, val moreCount: Int) : BottomBarTitle
    }
}

// One-time events of the main screen, executed by FileListActivity.
internal sealed interface FileListEvent {
    data class ScrollTo(val position: ScrollPosition) : FileListEvent

    data class ShowToast(@StringRes val textRes: Int) : FileListEvent

    data class ShowBookmarkExists(val existing: BookmarkDirectory) : FileListEvent

    // The file name field selects the name without the extension.
    data class SetCreateFileName(val name: String) : FileListEvent

    data class OpenInNewTask(val path: Path) : FileListEvent

    data class ViewFile(
        val file: FileItem,
        val withChooser: Boolean,
        val files: List<FileItem>, // the list on the screen, for the image viewer
    ) : FileListEvent

    // The type is chosen by the user, not known from the name.
    data class ViewFileAs(
        val path: Path,
        val uri: Uri,
        val mimeType: MimeType,
        val withChooser: Boolean,
    ) : FileListEvent

    data class InstallApk(val uri: Uri) : FileListEvent

    data class Share(val paths: List<Path>, val mimeTypes: List<MimeType>) : FileListEvent

    data class CopyPath(val path: Path) : FileListEvent

    data class OpenInTermux(val path: Path) : FileListEvent

    // Finishes the activity with the picked paths.
    data class Pick(val paths: LinkedHashSet<Path>, val pickOptions: PickOptions) : FileListEvent

    data object Finish : FileListEvent

    // Ответ на объяснение перед запросом разрешения: «Не сейчас», «Назад» — shouldRequest = false
    data class PermissionRationaleResult(
        val rationale: PermissionRationale,
        val shouldRequest: Boolean,
    ) : FileListEvent

    // «Разрешить» на экране «Нет доступа к файлам» — сразу экран системы
    data object RequestAllFilesAccess : FileListEvent

    // Запущена фоновая операция: повод второй раз спросить про уведомления
    data object FileJobStarted : FileListEvent
}

// Объяснение перед запросом разрешения — PermissionRationalePage в permissionStack. Ответ — FileListEvent
// PermissionRationaleResult для FileListPermissions: у неё лаунчеры
internal enum class PermissionRationale(
    @StringRes val titleRes: Int,
    @StringRes val messageRes: Int,
    @StringRes val confirmRes: Int,
) {
    ALL_FILES_ACCESS(
        R.string.permission_all_files_access_title, R.string.permission_all_files_access_message,
        R.string.open_settings,
    ),
    NOTIFICATION(
        R.string.permission_notification_title, R.string.permission_notification_message, R.string.permission_allow,
    ),
}
