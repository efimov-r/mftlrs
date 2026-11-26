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
import android.text.TextUtils
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asFlow
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.SymbolicLinkFailure
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.createDummyArchiveRoot
import me.zhanghai.android.files.file.createSymbolicLinks
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isArchiveFile
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.isListable
import me.zhanghai.android.files.file.listablePath
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.data.BreadcrumbData
import me.zhanghai.android.files.filelist.data.BreadcrumbLiveData
import me.zhanghai.android.files.filelist.data.CreateArchiveType
import me.zhanghai.android.files.filelist.data.FileItemSet
import me.zhanghai.android.files.filelist.data.FileListLiveData
import me.zhanghai.android.files.filelist.data.FileSortOptionsLiveData
import me.zhanghai.android.files.filelist.data.FileViewSortPathSpecificLiveData
import me.zhanghai.android.files.filelist.data.FileViewTypeLiveData
import me.zhanghai.android.files.filelist.data.LastPickDirectories
import me.zhanghai.android.files.filelist.data.PasteMode
import me.zhanghai.android.files.filelist.data.PasteState
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.data.SearchFileListLiveData
import me.zhanghai.android.files.filelist.data.SearchState
import me.zhanghai.android.files.filelist.data.TrailLiveData
import me.zhanghai.android.files.filelist.data.fileItemSetOf
import me.zhanghai.android.files.filelist.ui.FileItemListener
import me.zhanghai.android.files.filelist.ui.FileListBottomBarAction
import me.zhanghai.android.files.filelist.ui.FileListCreateStep
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction
import me.zhanghai.android.files.filelist.ui.FileListTopBarAction
import me.zhanghai.android.files.filelist.ui.ScrollPosition
import me.zhanghai.android.files.filelist.ui.isFileSelectable
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.provider.archive.archiveRefresh
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.FileSortOptions
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.settings.OpenApkDefaultAction
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.asFileNameOrNull
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.takeIfNotEmpty
import me.zhanghai.android.files.util.valueCompat
import java.io.Closeable

// TODO: Use SavedStateHandle to save state.
// The state and the actions of the main screen;
// FileListActivity executes the one-time events.
class FileListViewModel : ViewModel(), FileItemListener {
    private val trailLiveData = TrailLiveData()
    val hasTrail: Boolean
        get() = trailLiveData.value != null
    val pendingState: Parcelable?
        get() = trailLiveData.valueCompat.pendingState

    // The scroll position of the list, updated by FileListActivity; saved in the trail
    // when navigating away.
    var scrollPosition = ScrollPosition(0, 0)

    fun navigateTo(path: Path) {
        revealPath = null
        collapseSearch()
        trailLiveData.navigateTo(scrollPosition, path)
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
        collapseSearch()
        revealPath = navigation.revealPath
        trailLiveData.navigateTo(scrollPosition, navigation.directory)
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
        collapseSearch()
        resetTo(path)
    }

    fun resetTo(path: Path) = trailLiveData.resetTo(path)

    fun navigateUp(): Boolean = trailLiveData.navigateUp()

    val currentPathLiveData = trailLiveData.map { it.currentPath }
    val currentPath: Path
        get() = currentPathLiveData.valueCompat

    private val _searchStateLiveData = MutableLiveData(SearchState(false, ""))
    val searchStateLiveData: LiveData<SearchState> = _searchStateLiveData
    val searchState: SearchState
        get() = _searchStateLiveData.valueCompat

    // A new query is a new list: the selection ends (see endSelectionForNewList()).
    fun search(query: String) {
        val searchState = _searchStateLiveData.valueCompat
        if (searchState.isSearching && searchState.query == query) {
            return
        }
        endSelectionForNewList()
        _searchStateLiveData.value = SearchState(true, query)
    }

    fun stopSearching() {
        val searchState = _searchStateLiveData.valueCompat
        if (!searchState.isSearching) {
            return
        }
        _searchStateLiveData.value = SearchState(false, "")
    }

    private val _fileListLiveData =
        FileListSwitchMapLiveData(currentPathLiveData, _searchStateLiveData)
    val fileListLiveData: LiveData<Stateful<List<FileItem>>>
        get() = _fileListLiveData
    val fileListStateful: Stateful<List<FileItem>>
        get() = _fileListLiveData.valueCompat

    fun reload() {
        val path = currentPath
        if (path.isArchivePath) {
            path.archiveRefresh()
        }
        _fileListLiveData.reload()
    }

    // Whether the refresh indicator is kept after a fast reload asked by the user.
    private var isRefreshHeld = false
    private var refreshHoldJob: Job? = null

    // A reload asked by the user (swipe, the refresh button, the menu, Ctrl+R): the indicator is
    // shown for REFRESH_INDICATOR_MIN_MILLIS at least, otherwise a fast reload is not noticed.
    fun refresh() {
        refreshHoldJob?.cancel()
        setRefreshHeld(true)
        refreshHoldJob = viewModelScope.launch {
            delay(REFRESH_INDICATOR_MIN_MILLIS)
            setRefreshHeld(false)
        }
        reload()
    }

    private fun setRefreshHeld(held: Boolean) {
        isRefreshHeld = held
        val stateful = fileListStateful
        val isSearching = searchState.isSearching
        _uiState.update { it.copy(content = it.content.withStatus(stateful, isSearching, held)) }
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

    val breadcrumbLiveData: LiveData<BreadcrumbData> = BreadcrumbLiveData(trailLiveData)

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

    // The screen state for Compose. No strings: Compose builds the text. The live data above are observed only
    // while the screen collects the state, otherwise FileListLiveData would reload in background.
    private val _uiState = MutableStateFlow(FileListUiState())
    internal val uiState: StateFlow<FileListUiState> = flow {
        coroutineScope {
            launch { currentPathLiveData.asFlow().collect { onCurrentPathChanged() } }
            launch { searchViewExpandedLiveData.asFlow().collect { onSearchViewExpandedChanged(it) } }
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
            launch { fileListLiveData.asFlow().collect { onFileListChanged(it) } }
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

    private fun onSearchViewExpandedChanged(expanded: Boolean) {
        _uiState.update { it.copy(topBar = it.topBar.copy(isSearchExpanded = expanded)) }
        updateViewType()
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
                content = it.content.copy(viewType = viewType),
                topBar = it.topBar.copy(viewType = viewType),
            )
        }
    }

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

    // The search directory while there are search results, otherwise null.
    private val searchDirectory: Path?
        get() = if (searchState.isSearching) currentPath else null

    private fun onFileNameEllipsizeChanged(fileNameEllipsize: TextUtils.TruncateAt) {
        _uiState.update { it.copy(content = it.content.copy(nameEllipsize = fileNameEllipsize)) }
    }

    private fun onFileListChanged(stateful: Stateful<List<FileItem>>) {
        val files = stateful.value
        val isSearching = searchState.isSearching
        val throwable = (stateful as? Failure)?.throwable
        if (throwable != null) {
            throwable.printStackTrace()
            if (!files.isNullOrEmpty()) {
                _events.trySend(FileListEvent.ShowError(throwable.toString()))
            }
        }
        _uiState.update {
            it.copy(
                content = it.content.withStatus(stateful, isSearching, isRefreshHeld),
                topBar = it.topBar.copy(subtitle = fileListSubtitle(stateful, isSearching)),
            )
        }
        if (files != null) {
            updateFiles()
        } else {
            // A new directory starts from the top, as the cleared RecyclerView did.
            _uiState.update { it.copy(content = it.content.copy(files = emptyList())) }
            _events.trySend(FileListEvent.ScrollTo(ScrollPosition(0, 0)))
        }
        if (stateful is Success) {
            (pendingState as? ScrollPosition)?.let { _events.trySend(FileListEvent.ScrollTo(it)) }
            revealPendingPath()
        }
    }

    // Was FileListFragment.updateAdapterFileList(), and sorting in the removed FileListAdapter.
    private fun updateFiles() {
        // May be called by sort options before the file list has a value.
        val allFiles = _fileListLiveData.value?.value ?: return
        val topBar = _uiState.value.topBar
        val isSearching = searchState.isSearching
        val files = filterAndSortFiles(
            allFiles, topBar.showHiddenFiles, topBar.sortOptions, searchDirectory,
            topBar.isSearchDirectoriesFirst
        )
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
    // the intent of FileListActivity.
    fun start(intent: Intent, callingPackage: String?) {
        if (hasTrail) {
            return
        }
        this.callingPackage = callingPackage
        var path = intent.extraPath
        var pickOptions: PickOptions? = null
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
            ACTION_VIEW_DOWNLOADS ->
                path = Paths.get(
                    Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS
                    ).path
                )
            else ->
                if (path != null) {
                    val mimeType = intent.type?.asMimeTypeOrNull()
                    if (mimeType != null && path.isArchiveFile(mimeType)) {
                        path = path.createArchiveRootPath()
                    }
                }
        }
        if (path == null && pickOptions != null) {
            path = LastPickDirectories.get(callingPackage, pickOptions.mode)
        }
        if (path == null) {
            path = Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat
        }
        resetTo(path)
        if (pickOptions != null) {
            this.pickOptions = pickOptions
            if (pickOptions.allowMultiple) {
                startSelectionMode() // isSelectionPersistent
            }
        }
    }

    private var searchJob: Job? = null

    // The selection lives in one list: opening and closing the search end it, as going to
    // another directory does (see endSelectionForNewList()).
    fun expandSearch() {
        endSelectionForNewList()
        isSearchViewExpanded = true
        debounceSearch()
    }

    fun collapseSearch() {
        if (!isSearchViewExpanded) {
            return
        }
        endSelectionForNewList()
        isSearchViewExpanded = false
        stopSearching()
    }

    fun onSearchQueryChange(query: String) {
        searchViewQuery = query
        debounceSearch()
    }

    fun onSearchSubmit(query: String) {
        searchJob?.cancel()
        search(query)
    }

    // Was DebouncedRunnable: searches a second after the last change of the query.
    private fun debounceSearch() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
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
            FileListTopBarAction.VIEW_SORT_PATH_SPECIFIC ->
                isViewSortPathSpecific = !isViewSortPathSpecific
            FileListTopBarAction.NEW_TASK -> sendEvent(FileListEvent.OpenInNewTask(currentPath))
            FileListTopBarAction.NAVIGATE_TO ->
                showDialog(FileListDialog.NavigateToPath(currentPath))
            FileListTopBarAction.REFRESH -> refresh()
            FileListTopBarAction.SELECT ->
                if (isSelectionMode) stopSelectionMode() else startSelectionMode()
            FileListTopBarAction.SHOW_HIDDEN_FILES ->
                Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(
                    !Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
                )
            FileListTopBarAction.COPY_PATH -> copyPathToClipboard(currentPath)
            FileListTopBarAction.OPEN_IN_TERMINAL -> {
                val path = currentPath
                if (path.isLinuxPath) {
                    sendEvent(FileListEvent.OpenInTerminal(path))
                }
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
                    KeyEvent.KEYCODE_C ->
                        it == FileListSelectionAction.COPY ||
                            it == FileListSelectionAction.COPY_EXTRACT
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
            FileListSelectionAction.COPY, FileListSelectionAction.COPY_EXTRACT -> copyFiles(files)
            FileListSelectionAction.DELETE ->
                showDialog(FileListDialog.ConfirmDeleteFiles(files.toFileItemSet()))
            FileListSelectionAction.EXTRACT -> extractFiles(files)
            FileListSelectionAction.ARCHIVE ->
                showDialog(FileListDialog.CreateArchive(files.toFileItemSet()))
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
            // Окно: абсолютная или относительная, имя — при одной цели
            FileListBottomBarAction.CREATE_LINKS ->
                showDialog(FileListDialog.CreateSymbolicLinks(pasteState.files.map { it.path }, currentPath))
        }
    }

    // Result of FileListCreateLinkModal. A link is a single system call, so no background job: the dialog waits and
    // shows the error itself; the "links" mode stays until all are created. A network call can't be stopped, so the
    // dialog stops waiting after CREATE_LINKS_TIMEOUT_MILLIS and the call goes on in the background.
    internal fun onCreateSymbolicLinksOk(name: String?, isRelative: Boolean) {
        val dialog = _uiState.value.dialog as? FileListDialog.CreateSymbolicLinks ?: return
        if (dialog.creation.isCreating) return
        showDialog(dialog.copy(creation = SymbolicLinkCreation(isCreating = true)))
        viewModelScope.launch {
            val failures = createSymbolicLinksWaiting(dialog.targets, dialog.directory, name, isRelative)
            val current = _uiState.value.dialog as? FileListDialog.CreateSymbolicLinks
            if (current?.id != dialog.id) return@launch // окно уже закрыли
            val error = createSymbolicLinksError(failures, dialog.targets.size)
            if (error == null) {
                dismissDialog()
                clearPasteState()
            } else {
                // «Повторить» — только несозданные
                val targets = failures?.map { it.target } ?: dialog.targets
                showDialog(current.copy(targets = targets, creation = SymbolicLinkCreation(error = error)))
            }
        }
    }

    // FileListCreatePanel: each opening is new — empty fields are the caller's, a link result of the previous opening
    // is not taken.
    internal fun openCreatePanel(step: FileListCreateStep) {
        _uiState.update { it.copy(createPanel = FileListUiState.CreatePanel(step)) }
    }

    // null — close the panel.
    internal fun onCreateStepChange(step: FileListCreateStep?) {
        _uiState.update { state -> state.copy(createPanel = step?.let { state.createPanel?.copy(step = it) }) }
    }

    // Result of the "Link" step of FileListCreatePanel: the same creation as above, one target. The panel waits and
    // shows the error itself, and closes when created.
    internal fun onCreateLinkOk(target: Path, name: String, isRelative: Boolean) {
        val panel = _uiState.value.createPanel ?: return
        if (panel.linkCreation.isCreating) return
        val directory = currentPath
        if (target.fileSystem != directory.fileSystem) return // выбор цели не даёт другое хранилище
        updateCreatePanel(panel.id) { it.copy(linkCreation = SymbolicLinkCreation(isCreating = true)) }
        viewModelScope.launch {
            val failures = createSymbolicLinksWaiting(listOf(target), directory, name, isRelative)
            val error = createSymbolicLinksError(failures, 1)
            updateCreatePanel(panel.id) {
                // Создана — панель закрывается, если её не увели с шага ссылки
                if (error == null && it.step == FileListCreateStep.LINK) {
                    null
                } else {
                    it.copy(linkCreation = SymbolicLinkCreation(error = error))
                }
            }
        }
    }

    // The fields of the "Link" step have changed: the previous error goes away.
    internal fun clearCreateLinkError() {
        val panel = _uiState.value.createPanel ?: return
        if (panel.linkCreation.error == null) return
        updateCreatePanel(panel.id) { it.copy(linkCreation = SymbolicLinkCreation()) }
    }

    // Only the same opening: the panel has been closed or opened again — leave it alone.
    private fun updateCreatePanel(
        id: Long,
        update: (FileListUiState.CreatePanel) -> FileListUiState.CreatePanel?,
    ) {
        _uiState.update { state ->
            val panel = state.createPanel
            if (panel != null && panel.id == id) state.copy(createPanel = update(panel)) else state
        }
    }

    // null — the storage hasn't answered in CREATE_LINKS_TIMEOUT_MILLIS; a network call can't be stopped, so it goes
    // on in the background.
    private suspend fun createSymbolicLinksWaiting(
        targets: List<Path>,
        directory: Path,
        name: String?,
        isRelative: Boolean,
    ): List<SymbolicLinkFailure>? {
        val creation = viewModelScope.async(Dispatchers.IO) {
            createSymbolicLinks(targets, directory, name, isRelative)
        }
        return withTimeoutOrNull(CREATE_LINKS_TIMEOUT_MILLIS) { creation.await() }
    }

    // null — all created.
    private fun createSymbolicLinksError(failures: List<SymbolicLinkFailure>?, totalCount: Int): CreateSymbolicLinksError? =
        when {
            failures == null -> CreateSymbolicLinksError(emptyList(), 0, null)
            failures.isEmpty() -> null
            else -> CreateSymbolicLinksError(failures.map { it.name }, totalCount, failures.first().reason)
        }

    // The name of a single link: empty — the button is disabled without a message.
    internal fun checkSymbolicLinkName(name: String): NameInput =
        checkFileName(name, null) { getFileWithName(it) != null }

    override fun openFile(file: FileItem) {
        val pickOptions = pickOptions
        if (pickOptions != null) {
            if (file.attributes.isDirectory) {
                navigateTo(file.path)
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
            showDialog(FileListDialog.BrokenSymbolicLink(file))
            return
        }
        if (file.mimeType.isApk) {
            openApk(file)
            return
        }
        if (file.isListable) {
            navigateTo(file.listablePath)
            return
        }
        openFileWithIntent(file, false)
    }

    private fun openApk(file: FileItem) {
        if (!file.isListable) {
            installApk(file)
            return
        }
        when (Settings.OPEN_APK_DEFAULT_ACTION.valueCompat) {
            OpenApkDefaultAction.INSTALL -> installApk(file)
            OpenApkDefaultAction.VIEW -> viewApk(file)
            OpenApkDefaultAction.ASK -> showDialog(FileListDialog.OpenApk(file))
        }
    }

    fun installApk(file: FileItem) {
        val path = file.path
        val uri = path.installPackageUriOrNull()
        if (uri != null) {
            sendEvent(FileListEvent.InstallApk(uri))
        } else {
            FileJobService.installApk(path, application)
        }
    }

    fun viewApk(file: FileItem) {
        navigateTo(file.listablePath)
    }

    override fun openFileWith(file: FileItem) {
        openFileWithIntent(file, true)
    }

    private fun openFileWithIntent(file: FileItem, withChooser: Boolean) {
        val path = file.path
        if (path.isArchivePath) {
            FileJobService.open(path, file.mimeType, withChooser, application)
        } else {
            // The image viewer needs the ordered list on the screen.
            sendEvent(FileListEvent.ViewFile(file, withChooser, _uiState.value.content.files))
        }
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
        showDialog(FileListDialog.ConfirmDeleteFiles(fileItemSetOf(file)))
    }

    override fun showRenameFileDialog(file: FileItem) {
        showDialog(FileListDialog.RenameFile(file))
    }

    override fun extractFile(file: FileItem) {
        copyFile(file.createDummyArchiveRoot())
    }

    override fun showCreateArchiveDialog(file: FileItem) {
        showDialog(FileListDialog.CreateArchive(fileItemSetOf(file)))
    }

    override fun shareFile(file: FileItem) {
        share(file.path, file.mimeType)
    }

    // Рабочая ссылка — выбор «путь ссылки / путь цели»; цель уже известна, без обращения к ФС
    override fun copyPath(file: FileItem) {
        val dialog = copyPathDialog(file)
        if (dialog != null) showDialog(dialog) else copyPathToClipboard(file.path)
    }

    fun copyPathToClipboard(path: Path) {
        sendEvent(FileListEvent.CopyPath(path))
    }

    override fun addBookmark(file: FileItem) {
        addBookmark(file.path)
    }

    override fun createShortcut(file: FileItem) {
        sendEvent(FileListEvent.CreateShortcut(file.path, file.mimeType))
    }

    override fun showPropertiesDialog(file: FileItem) {
        showDialog(FileListDialog.Properties(file))
    }

    // Results of the dialogs in FileListDialogs.kt. The confirmations close the dialog
    // themselves; the name dialogs return the error for the field, or null when closed.

    fun dismissDialog() {
        _uiState.update { it.copy(dialog = null) }
    }

    fun replaceFile(file: FileItem) {
        pickFiles(fileItemSetOf(file))
    }

    fun deleteFiles(files: FileItemSet) {
        FileJobService.delete(makePathListForJob(files), application)
        deselectAfterAction(files)
    }

    // Result of FileListCreatePanel: the error for the field, or null when created — the panel closes.
    fun onCreateOk(text: String, isDirectory: Boolean): Int? =
        onFileNameOk(text, null) {
            FileJobService.create(currentPath.resolve(it), isDirectory, application)
            onCreateStepChange(null)
        }

    fun onRenameFileOk(file: FileItem, text: String): Int? =
        onFileNameOk(text, file.name) {
            FileJobService.rename(file.path, it, application)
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
                application
            )
            deselectAfterAction(files)
        }

    fun onNavigateToPathOk(initialPath: Path, text: String): Int? =
        onNameInput(checkPathName(text.trim(), initialPath.toUserFriendlyString())) {
            navigateTo(it.toPathOrNull()!!)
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
            NameInput.Unchanged -> dismissDialog()
            is NameInput.Invalid -> return input.errorRes
            is NameInput.Valid -> {
                dismissDialog()
                onValid(input.name)
            }
        }
        return null
    }

    internal fun showPermissionDialog(dialog: FileListPermissionDialog) {
        _uiState.update { it.copy(permissionDialog = dialog) }
    }

    fun dismissPermissionDialog() {
        _uiState.update { it.copy(permissionDialog = null) }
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
        showDialog(FileListDialog.ConfirmReplaceFile(file))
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

    private fun pasteFiles(targetDirectory: Path) {
        val pasteState = pasteState
        val sources = makePathListForJob(pasteState.files)
        if (pasteState.mode == PasteMode.COPY) {
            FileJobService.copy(sources, targetDirectory, application)
        } else {
            FileJobService.move(sources, targetDirectory, application)
        }
        clearPasteState()
    }

    private fun addBookmark(path: Path) {
        BookmarkDirectories.add(BookmarkDirectory(null, path))
        sendEvent(FileListEvent.ShowToast(R.string.file_add_bookmark_success))
    }

    // Without the paths inside another selected directory: it takes them along.
    private fun makePathListForJob(files: FileItemSet): List<Path> =
        files.pathsWithoutNested().sortedBy { it.toUri() }

    // A copy for a dialog: the selection is changed in place.
    private fun FileItemSet.toFileItemSet(): FileItemSet = FileItemSet().apply { addAll(this@toFileItemSet) }

    private fun showDialog(dialog: FileListDialog) {
        _uiState.update { it.copy(dialog = dialog) }
    }

    private fun sendEvent(event: FileListEvent) {
        _events.trySend(event)
    }

    override fun onCleared() {
        _fileListLiveData.close()
    }

    companion object {
        private val _pasteStateLiveData = MutableLiveData(PasteState())

        private const val ACTION_VIEW_DOWNLOADS =
            "me.zhanghai.android.files.intent.action.VIEW_DOWNLOADS"

        private const val SEARCH_DELAY_MILLIS = 1000L

        private const val REFRESH_INDICATOR_MIN_MILLIS = 500L
        private const val HIGHLIGHT_MILLIS = 1500L // подсветка файла после «Перейти к цели»
        private const val CREATE_LINKS_TIMEOUT_MILLIS = 15_000L // окно создания ссылок больше не ждёт хранилище
    }

    private class FileListSwitchMapLiveData(
        private val pathLiveData: LiveData<Path>,
        private val searchStateLiveData: LiveData<SearchState>
    ) : MediatorLiveData<Stateful<List<FileItem>>>(), Closeable {
        private var liveData: CloseableLiveData<Stateful<List<FileItem>>>? = null

        init {
            addSource(pathLiveData) { updateSource() }
            addSource(searchStateLiveData) { updateSource() }
        }

        private fun updateSource() {
            liveData?.let {
                removeSource(it)
                it.close()
            }
            val path = pathLiveData.valueCompat
            val searchState = searchStateLiveData.valueCompat
            val liveData = if (searchState.isSearching) {
                SearchFileListLiveData(path, searchState.query)
            } else {
                FileListLiveData(path)
            }
            this.liveData = liveData
            addSource(liveData) { value = it }
        }

        fun reload() {
            when (val liveData = liveData) {
                is FileListLiveData -> liveData.loadValue()
                is SearchFileListLiveData -> liveData.loadValue()
            }
        }

        override fun close() {
            liveData?.let {
                removeSource(it)
                it.close()
                this.liveData = null
            }
        }
    }
}

// The main screen state; each part goes to its own composable.
internal data class FileListUiState(
    val content: Content = Content(),
    val topBar: TopBar = TopBar(),
    val selectionBar: SelectionBar = SelectionBar(),
    val bottomBar: BottomBar = BottomBar(),
    val isNavigationOpen: Boolean = false, // the modal navigation drawer
    val dialog: FileListDialog? = null,
    // Separate from dialog: may be shown on resume over another dialog.
    val permissionDialog: FileListPermissionDialog? = null,
    val createPanel: CreatePanel? = null, // FileListCreatePanel; null — закрыта
) {
    // Панель «+»: id — открытие (результат создания ссылки из прежнего открытия не принимается), step — шаг,
    // linkCreation — создание ссылки с шага «Ссылка»
    data class CreatePanel(
        val step: FileListCreateStep,
        val id: Long = System.nanoTime(),
        val linkCreation: SymbolicLinkCreation = SymbolicLinkCreation(),
    )

    data class Content(
        val files: List<FileItem> = emptyList(), // filtered and sorted
        val isRefreshing: Boolean = false, // loading when there are files already
        val isLoading: Boolean = false, // loading without files
        val errorText: String? = null,
        val isEmpty: Boolean = false,
        val viewType: FileViewType = FileViewType.LIST,
        val isSelectionMode: Boolean = false, // checkboxes on the items
        val selectedPaths: Set<Path> = emptySet(),
        val pickOptions: PickOptions? = null,
        val nameEllipsize: TextUtils.TruncateAt = TextUtils.TruncateAt.END,
        val highlightedPath: Path? = null, // briefly highlighted after "go to target" of a link
    )

    data class TopBar(
        val pickOptions: PickOptions? = null, // the title depends on it
        val subtitle: Subtitle? = null,
        val isSearchExpanded: Boolean = false,
        val searchQuery: String = "", // the initial text of the search field
        val viewType: FileViewType = FileViewType.LIST, // of the search results in the search
        val sortOptions: FileSortOptions = FileSortOptions(By.NAME, Order.ASCENDING, true),
        val isSearchDirectoriesFirst: Boolean = false,
        val isViewSortPathSpecific: Boolean = false,
        val canSelectMultiple: Boolean = true, // the selection button and Ctrl+A
        val isSelectionMode: Boolean = false, // the selection button is checked
        val showHiddenFiles: Boolean = false,
        val isLinuxPath: Boolean = false, // "Open in terminal" in the menu
    ) {
        // Going to another directory would drop the selection and the search results. When picking for another app,
        // the last pick directory is opened instead.
        val canNavigateTo: Boolean
            get() = pickOptions == null && !isSelectionMode && !isSearchExpanded
    }

    sealed interface Subtitle {
        data object Loading : Subtitle

        data object Error : Subtitle

        data class Counts(val directoryCount: Int, val fileCount: Int) : Subtitle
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

    data class ShowError(val text: String) : FileListEvent // a toast, when there are files already

    data class ShowToast(@StringRes val textRes: Int) : FileListEvent

    // The file name field selects the name without the extension.
    data class SetCreateFileName(val name: String) : FileListEvent

    data class OpenInNewTask(val path: Path) : FileListEvent

    data class ViewFile(
        val file: FileItem,
        val withChooser: Boolean,
        val files: List<FileItem>, // the list on the screen, for the image viewer
    ) : FileListEvent

    data class InstallApk(val uri: Uri) : FileListEvent

    data class Share(val paths: List<Path>, val mimeTypes: List<MimeType>) : FileListEvent

    data class CopyPath(val path: Path) : FileListEvent

    data class OpenInTerminal(val path: Path) : FileListEvent

    data class CreateShortcut(val path: Path, val mimeType: MimeType) : FileListEvent

    // Finishes the activity with the picked paths.
    data class Pick(val paths: LinkedHashSet<Path>, val pickOptions: PickOptions) : FileListEvent

    data object Finish : FileListEvent
}

// The dialogs of the main screen (FileListDialogs.kt).
internal sealed interface FileListDialog {
    data class Properties(val file: FileItem) : FileListDialog // FilePropertiesDialog


    data class NavigateToPath(val path: Path) : FileListDialog

    data class ConfirmReplaceFile(val file: FileItem) : FileListDialog

    data class ConfirmDeleteFiles(val files: FileItemSet) : FileListDialog

    data class CreateArchive(val files: FileItemSet) : FileListDialog

    data class RenameFile(val file: FileItem) : FileListDialog

    data class OpenApk(val file: FileItem) : FileListDialog

    data class BrokenSymbolicLink(val file: FileItem) : FileListDialog // FileListBrokenLinkModal

    // FileListCopyPathModal: путь ссылки или путь цели
    data class CopyPath(val linkPath: Path, val targetPath: Path) : FileListDialog

    // FileListCreateLinkModal: ссылки на targets в directory. id — новое окно (сброс имени; результат создания из
    // прежнего окна не принимается)
    data class CreateSymbolicLinks(
        val targets: List<Path>,
        val directory: Path,
        val id: Long = System.nanoTime(),
        val creation: SymbolicLinkCreation = SymbolicLinkCreation(),
    ) : FileListDialog
}

// Создание ссылок, которого ждёт окно «Создать ссылки здесь» или шаг «Ссылка» панели «+»: isCreating — ждём
// хранилище, «Создать» неактивна; error — что не вышло, окно остаётся
internal data class SymbolicLinkCreation(
    val isCreating: Boolean = false,
    val error: CreateSymbolicLinksError? = null,
)

// failedNames пуст — хранилище не ответило за CREATE_LINKS_TIMEOUT_MILLIS, ссылки могли не создаться
internal data class CreateSymbolicLinksError(
    val failedNames: List<String>,
    val totalCount: Int,
    val reason: String?,
)

// The rationale dialogs of the permission requests. The
// result goes to FileListPermissions, which has the permission launchers.
internal enum class FileListPermissionDialog(@StringRes val messageRes: Int, @StringRes val confirmRes: Int) {
    ALL_FILES_ACCESS(R.string.all_files_access_rationale_message, android.R.string.ok),
    STORAGE(R.string.storage_permission_rationale_message, android.R.string.ok),
    STORAGE_IN_SETTINGS(R.string.storage_permission_permanently_denied_message, R.string.open_settings),
    NOTIFICATION(R.string.notification_permission_rationale_message, android.R.string.ok),
    NOTIFICATION_IN_SETTINGS(R.string.notification_permission_permanently_denied_message, R.string.open_settings),
}
