/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.ui.FileListTopBarAction
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.ui.compose.MftlrsSegmentedRow
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PageFrame
import me.zhanghai.android.files.ui.page.PagePreview

// Ширина «Вид и сортировка» в широком окне — окно у кнопки (PagePopover)
private val POPOVER_WIDTH = 360.dp

private const val SCRIM_ALPHA = 0.12f // слабее обычного: список за окном должен быть виден

private val HORIZONTAL_PADDING = 16.dp
private val ITEM_MIN_HEIGHT = 48.dp

private const val TAG = "viewSortPanel"

// «Вид и сортировка»: не закрывается при выборе — изменения видны в списке сразу. Без заголовка: закрывают тапом мимо,
// «Назад» и свайпом панели вниз. В широком окне — у кнопки (anchor стека в FileListRoot)
@Parcelize
internal data object ViewSortPage : MftlrsPage {
    override val dialogWidth: Dp
        get() = POPOVER_WIDTH

    override val scrimAlpha: Float
        get() = SCRIM_ALPHA

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val state by screen.uiState.collectAsStateWithLifecycle()

        ViewSortPageContent(
            state = state.topBar,
            onAction = { screen.onTopBarAction(it) },
        )
    }
}

// Вид и способ сортировки — ряды сегментов; флажки — переключатели. В поиске — только вид, «Сначала папки»
// выдачи и «Показывать скрытые»: выдача не сортируется. «Показывать скрытые» — для всего приложения, за разделителем
@Composable
private fun ViewSortPageContent(
    state: FileListUiState.TopBar,
    onAction: (FileListTopBarAction) -> Unit,
) {
    val sortOptions = state.sortOptions
    val isSearch = state.isSearchExpanded
    val isDirectoriesFirst = if (isSearch) state.isSearchDirectoriesFirst else sortOptions.isDirectoriesFirst

    MftlrsSegmentedRow(
        options = listOf(FileViewType.LIST, FileViewType.GRID),
        selected = state.viewType,
        label = {
            stringResource(
                when (it) {
                    FileViewType.LIST -> R.string.file_list_action_view_list
                    FileViewType.GRID -> R.string.file_list_action_view_grid
                }
            )
        },
        onSelect = {
            onAction(
                when (it) {
                    FileViewType.LIST -> FileListTopBarAction.VIEW_LIST
                    FileViewType.GRID -> FileListTopBarAction.VIEW_GRID
                }
            )
        },
        modifier = Modifier
            .testTag(TAG)
            .padding(horizontal = HORIZONTAL_PADDING),
    )

    if (!isSearch) {
        MftlrsSegmentedRow(
            options = listOf(By.NAME, By.TYPE, By.SIZE, By.LAST_MODIFIED),
            selected = sortOptions.by,
            label = {
                stringResource(
                    when (it) {
                        By.NAME -> R.string.file_list_action_sort_by_name
                        By.TYPE -> R.string.file_list_action_sort_by_type
                        By.SIZE -> R.string.file_list_action_sort_by_size
                        By.LAST_MODIFIED -> R.string.file_list_action_sort_by_last_modified
                    }
                )
            },
            onSelect = {
                onAction(
                    when (it) {
                        By.NAME -> FileListTopBarAction.SORT_BY_NAME
                        By.TYPE -> FileListTopBarAction.SORT_BY_TYPE
                        By.SIZE -> FileListTopBarAction.SORT_BY_SIZE
                        By.LAST_MODIFIED -> FileListTopBarAction.SORT_BY_LAST_MODIFIED
                    }
                )
            },
            modifier = Modifier
                .padding(horizontal = HORIZONTAL_PADDING)
                .padding(top = 12.dp, bottom = 4.dp),
        )
        SwitchItem(R.string.file_list_action_sort_order_ascending, sortOptions.order == Order.ASCENDING) {
            onAction(FileListTopBarAction.SORT_ORDER_ASCENDING)
        }
    } else {
        Spacer(modifier = Modifier.height(8.dp))
    }
    SwitchItem(R.string.file_list_action_sort_directories_first, isDirectoriesFirst) {
        onAction(FileListTopBarAction.SORT_DIRECTORIES_FIRST)
    }
    if (!isSearch) {
        SwitchItem(R.string.file_list_action_view_sort_path_specific, state.isViewSortPathSpecific) {
            onAction(FileListTopBarAction.VIEW_SORT_PATH_SPECIFIC)
        }
    }
    HorizontalDivider(modifier = Modifier.padding(horizontal = HORIZONTAL_PADDING, vertical = 4.dp))
    SwitchItem(R.string.file_list_action_show_hidden_files, state.showHiddenFiles) {
        onAction(FileListTopBarAction.SHOW_HIDDEN_FILES)
    }
}

// Строка с переключателем: нажимается вся
@Composable
private fun SwitchItem(
    @StringRes textRes: Int,
    isChecked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = isChecked, role = Role.Switch, onValueChange = { onClick() })
            .heightIn(min = ITEM_MIN_HEIGHT)
            .padding(horizontal = HORIZONTAL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(textRes),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Switch(
            checked = isChecked,
            onCheckedChange = null,
        )
    }
}

@PreviewLightDark
@Composable
private fun ViewSortPageSheetPreview() {
    PagePreview(title = null, isDialog = false) {
        ViewSortPageContent(state = FileListUiState.TopBar(), onAction = {})
    }
}

// В поиске: только вид, «Сначала папки» и «Показывать скрытые»
@PreviewLightDark
@Composable
private fun ViewSortPageSearchPopoverPreview() {
    PagePreview(title = null, frame = PageFrame.POPOVER, width = POPOVER_WIDTH) {
        ViewSortPageContent(
            state = FileListUiState.TopBar(isSearchExpanded = true, viewType = FileViewType.GRID),
            onAction = {},
        )
    }
}
