/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import android.os.Parcelable
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.closedFolderProblem
import me.zhanghai.android.files.file.errorText
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.data.DirectoryNotFoundException
import me.zhanghai.android.files.filelist.data.MissingPlace
import me.zhanghai.android.files.filelist.selectionCounts
import me.zhanghai.android.files.filelist.ui.page.fixClosedFolders
import me.zhanghai.android.files.filelist.ui.page.fixTextRes
import me.zhanghai.android.files.provider.root.ClosedFolderProblem
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.ui.compose.MftlrsButton
import me.zhanghai.android.files.ui.compose.MftlrsFastScrollbar
import me.zhanghai.android.files.ui.compose.MftlrsStatusMessage

private val GRID_COLUMN_WIDTH = 180.dp // как FileListFragment.updateSpanCount: ширина / 180 dp, не меньше 2
private const val HIGHLIGHT_ALPHA = 0.24f
private const val HIGHLIGHT_ANIMATION_MILLIS = 400
private const val COUNTS_ITEM_KEY = "mftlrs:counts" // ключи файлов — пути

// Позиция прокрутки для TrailData вместо состояния GridLayoutManager
@Parcelize
data class ScrollPosition(val index: Int, val offset: Int) : Parcelable

internal val LazyGridState.scrollPosition: ScrollPosition
    get() = ScrollPosition(firstVisibleItemIndex, firstVisibleItemScrollOffset)

internal fun LazyGridState.scrollTo(position: ScrollPosition) {
    requestScrollToItem(position.index, position.offset) // применится при следующем измерении
}

@Composable
internal fun FileListContent(
    state: FileListUiState.Content,
    gridState: LazyGridState, // во фрагменте: позиция прокрутки уходит в TrailData и Bundle
    listener: FileItemListener,
    bottomInset: Dp, // под панелью навигации: список уходит под неё, последний элемент — над ней
    isRefreshOnButton: Boolean, // работу показывает «Обновить» на панели или на отметке островка: жест не ждёт
    onRefresh: () -> Unit,
    onRequestStorageAccess: () -> Unit, // «Разрешить» на «Нет доступа к файлам»
    isScrollbarSuppressed: Boolean = false, // список уезжает (сдвиг папок) — полоса прокрутки гаснет сразу
    // Заготовки строк проявляются медленно; уже были на экране (сосед свайпа, он же после перехода) — сразу
    isSkeletonFadeIn: Boolean = true,
    islandSpace: Dp = 0.dp, // высота островка на экране (FileListIsland), 0 — его нет
    directoryName: (Path) -> String, // как на крошках: корень хранилища — его имя
    onOpenDirectory: (Path) -> Unit, // папки больше нет — перейти в ту, что выше
    onOpenServerForm: () -> Unit, // сервер не принял вход или удалён из хранилищ — его параметры или добавление
) {
    val edgeMargin = dimensionResource(R.dimen.screen_edge_margin)
    val statusPadding = PaddingValues(start = edgeMargin, top = 12.dp, end = edgeMargin, bottom = 32.dp + bottomInset)

    Box(modifier = Modifier.fillMaxSize()) {
        // Без «Доступа ко всем файлам» Android показывает в общей памяти лишь часть файлов — вместо списка сообщение
        if (state.isStorageAccessMissing) {
            MftlrsStatusMessage(
                text = stringResource(R.string.file_list_storage_access_missing),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(statusPadding),
                iconRes = R.drawable.error_icon_240dp,
            ) {
                MftlrsButton(onClick = onRequestStorageAccess) { Text(stringResource(R.string.permission_allow)) }
            }
            return@Box
        }
        // «Пусто» и ошибка уезжают вниз вместе со списком: тянут всю область
        FileListPullRefresh(
            isRefreshing = state.isRefreshing,
            isRefreshOnButton = isRefreshOnButton,
            onRefresh = onRefresh,
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columnCount = when (state.viewType) {
                    FileViewType.LIST -> 1
                    FileViewType.GRID -> (maxWidth / GRID_COLUMN_WIDTH).toInt().coerceAtLeast(2)
                }

                MftlrsFastScrollbar(
                    state = gridState,
                    columnCount = columnCount,
                    modifier = Modifier.fillMaxSize(),
                    bottomPadding = bottomInset,
                    isSuppressed = isScrollbarSuppressed,
                ) {
                    FileGrid(
                        state = state,
                        gridState = gridState,
                        columnCount = columnCount,
                        // Последний элемент — над FAB и над островком выделения, он выше. При выборе нескольких файлов
                        // для другого приложения и при операциях на островке FAB стоит над островком
                        bottomPadding = run {
                            val fabPadding = dimensionResource(R.dimen.list_bottom_padding_with_fab)
                            val margin = dimensionResource(R.dimen.screen_edge_margin)
                            val islandPadding = maxOf(SELECTION_ISLAND_HEIGHT, islandSpace) + margin
                            when {
                                state.pickOptions?.allowMultiple == true -> fabPadding + islandPadding
                                islandSpace > SELECTION_ISLAND_HEIGHT -> fabPadding + islandPadding
                                else -> maxOf(fabPadding, islandPadding + 8.dp)
                            }
                        } + bottomInset,
                        listener = listener,
                    )
                }

                // Папка читается с нуля — заготовки строк на месте списка; у каждой папки — свои (проявление заново)
                if (state.isLoading) {
                    key(state.directory) {
                        FileListSkeleton(
                            viewType = state.viewType,
                            columnCount = columnCount,
                            isFadeIn = isSkeletonFadeIn,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            val statusModifier = Modifier
                .align(Alignment.Center)
                .padding(statusPadding)
            val error = state.error
            when {
                error != null -> ErrorMessage(
                    error = error,
                    directoryName = directoryName,
                    onOpenDirectory = onOpenDirectory,
                    onOpenServerForm = onOpenServerForm,
                    onRetry = onRefresh,
                    modifier = statusModifier,
                )
                state.isEmpty -> MftlrsStatusMessage(
                    text = stringResource(R.string.file_list_empty),
                    modifier = statusModifier,
                    iconRes = R.drawable.file_icon_240dp,
                )
            }
        }
    }
}

@Composable
private fun FileGrid(
    state: FileListUiState.Content,
    gridState: LazyGridState,
    columnCount: Int,
    bottomPadding: Dp,
    listener: FileItemListener,
) {
    // Защита от промаха: строки, которые только что встали на место, нажатий не принимают (FileListMoveGuard)
    val moveGuard = remember(gridState) { FileListMoveGuard() }
    val files = state.files
    SideEffect { moveGuard.onData(files) { gridState.layoutInfo.itemOffsets() } } // раскладка ещё прежняя
    LaunchedEffect(gridState, moveGuard) {
        snapshotFlow { gridState.layoutInfo }.collect { layout ->
            moveGuard.onLayout(SystemClock.uptimeMillis()) { layout.itemOffsets() }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columnCount),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
        contentPadding = PaddingValues(bottom = bottomPadding),
    ) {
        items(state.files, key = { it.path.toString() }) { file ->
            val key = file.path.toString()
            val canPress = remember(moveGuard, key) {
                { down: PointerInputChange ->
                    // Нажатие пришло раньше, чем snapshotFlow отдал новую раскладку, — сравнить сейчас
                    moveGuard.onLayout(SystemClock.uptimeMillis()) { gridState.layoutInfo.itemOffsets() }
                    moveGuard.canPress(key, down.uptimeMillis)
                }
            }
            val isChecked = file.path in state.selectedPaths
            // Подсветка после «Перейти к цели»: фон плавно загорается и гаснет
            val highlightColor by animateColorAsState(
                targetValue = if (file.path == state.highlightedPath) {
                    MaterialTheme.colorScheme.primary.copy(alpha = HIGHLIGHT_ALPHA)
                } else {
                    Color.Transparent
                },
                animationSpec = tween(HIGHLIGHT_ANIMATION_MILLIS),
            )
            val modifier = Modifier.background(highlightColor)
            when (state.viewType) {
                FileViewType.LIST -> FileListItem(
                    file = file,
                    isChecked = isChecked,
                    isSelectionMode = state.isSelectionMode,
                    pickOptions = state.pickOptions,
                    nameEllipsize = state.nameEllipsize,
                    listener = listener,
                    modifier = modifier,
                    canPress = canPress,
                )
                FileViewType.GRID -> FileGridItem(
                    file = file,
                    isChecked = isChecked,
                    isSelectionMode = state.isSelectionMode,
                    pickOptions = state.pickOptions,
                    nameEllipsize = state.nameEllipsize,
                    listener = listener,
                    modifier = modifier,
                    canPress = canPress,
                )
            }
        }
        // «2 папки, 5 файлов» — последней строкой, был подзаголовок сверху; в поиске — найденное. В режиме выбора нет:
        // внимание на выборе, отмеченное считает островок (владелец, 2026-12-11)
        if (!state.isSelectionMode && state.files.isNotEmpty()) {
            item(key = COUNTS_ITEM_KEY, span = { GridItemSpan(maxLineSpan) }, contentType = COUNTS_ITEM_KEY) {
                val counts = remember(state.files) { selectionCounts(state.files) }
                Text(
                    text = selectionCountsText(counts),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dimensionResource(R.dimen.screen_edge_margin), vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// Показать нечего. Папки (или архива) больше нет — кнопка в ближайшую папку выше, которая есть. Повтор не поможет —
// кнопка с тем, что поможет, дальше папка перечитается сама: не работает доступ к закрытым папкам (fixClosedFolders),
// сервер не принял вход или его нет в хранилищах (onOpenServerForm). Остальное — «Повторить», и когда идти некуда: карта
// памяти не подключена (подключат — папка прочитается и без кнопки)
@Composable
private fun ErrorMessage(
    error: Throwable,
    directoryName: (Path) -> String,
    onOpenDirectory: (Path) -> Unit,
    onOpenServerForm: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val notFound = error as? DirectoryNotFoundException
    val directory = notFound?.existingDirectory
    val text = when (notFound?.missingPlace) {
        null -> error.errorText(context)
        MissingPlace.DIRECTORY -> stringResource(R.string.file_list_directory_not_found)
        MissingPlace.ARCHIVE -> stringResource(R.string.file_list_archive_not_found)
        MissingPlace.VOLUME -> stringResource(R.string.file_list_volume_not_found)
    }
    // Root и запуск процесса обновление пробует само
    val closedFolderProblem = error.closedFolderProblem()
        ?.takeUnless { it == ClosedFolderProblem.ROOT_DENIED || it == ClosedFolderProblem.LAUNCH_FAILED }
    val serverFormTextRes = when (remember(error) { error.toFileError().reason }) {
        FileErrorReason.SERVER_REMOVED -> R.string.storage_add_server
        FileErrorReason.AUTHENTICATION -> R.string.storage_connection_settings
        else -> null
    }
    val buttonText = when {
        directory != null -> stringResource(R.string.file_list_open_directory_format, directoryName(directory))
        closedFolderProblem != null -> stringResource(closedFolderProblem.fixTextRes)
        serverFormTextRes != null -> stringResource(serverFormTextRes)
        else -> stringResource(R.string.retry)
    }
    val onClick = {
        when {
            directory != null -> onOpenDirectory(directory)
            closedFolderProblem != null -> fixClosedFolders(closedFolderProblem, context)
            serverFormTextRes != null -> onOpenServerForm()
            else -> onRetry()
        }
    }

    MftlrsStatusMessage(text, modifier, R.drawable.error_icon_240dp) {
        MftlrsButton(onClick = onClick) {
            Text(text = buttonText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
