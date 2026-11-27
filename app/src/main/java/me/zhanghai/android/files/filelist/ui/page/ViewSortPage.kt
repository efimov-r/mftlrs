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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SingleChoiceSegmentedButtonRowScope
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.ui.FileListTopBarAction
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PageFrame
import me.zhanghai.android.files.ui.page.PagePreview

// Ширина «Вид и сортировка» в широком окне — окно у кнопки (PagePopover)
internal val VIEW_SORT_POPOVER_WIDTH = 360.dp

private const val SCRIM_ALPHA = 0.12f // слабее обычного: список за окном должен быть виден

private val HORIZONTAL_PADDING = 16.dp
private val ITEM_MIN_HEIGHT = 48.dp
private val SEGMENT_MIN_FONT_SIZE = 11.sp

private const val TAG = "viewSortPanel"

// «Вид и сортировка»: не закрывается при выборе — изменения видны в списке сразу. Без заголовка: закрывают тапом мимо,
// «Назад» и свайпом панели вниз. В широком окне — у кнопки (anchor стека в FileListRoot)
@Parcelize
internal data object ViewSortPage : MftlrsPage {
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

    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .testTag(TAG)
            .fillMaxWidth()
            .padding(horizontal = HORIZONTAL_PADDING),
    ) {
        Segment(0, 2, R.string.file_list_action_view_list, state.viewType == FileViewType.LIST) {
            onAction(FileListTopBarAction.VIEW_LIST)
        }
        Segment(1, 2, R.string.file_list_action_view_grid, state.viewType == FileViewType.GRID) {
            onAction(FileListTopBarAction.VIEW_GRID)
        }
    }

    if (!isSearch) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HORIZONTAL_PADDING)
                .padding(top = 12.dp, bottom = 4.dp),
        ) {
            Segment(0, 4, R.string.file_list_action_sort_by_name, sortOptions.by == By.NAME) {
                onAction(FileListTopBarAction.SORT_BY_NAME)
            }
            Segment(1, 4, R.string.file_list_action_sort_by_type, sortOptions.by == By.TYPE) {
                onAction(FileListTopBarAction.SORT_BY_TYPE)
            }
            Segment(2, 4, R.string.file_list_action_sort_by_size, sortOptions.by == By.SIZE) {
                onAction(FileListTopBarAction.SORT_BY_SIZE)
            }
            Segment(3, 4, R.string.file_list_action_sort_by_last_modified, sortOptions.by == By.LAST_MODIFIED) {
                onAction(FileListTopBarAction.SORT_BY_LAST_MODIFIED)
            }
        }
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

// Галочка — только в ряду из двух (правило владельца, compose.md): из двух без неё не видно, какой выбран; от трёх
// выбранный виден по заливке, а галочка отняла бы место у текста. Длинный текст уменьшается до SEGMENT_MIN_FONT_SIZE,
// дальше — многоточие
@Composable
private fun SingleChoiceSegmentedButtonRowScope.Segment(
    index: Int,
    count: Int,
    @StringRes textRes: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    SegmentedButton(
        selected = isSelected,
        onClick = onClick,
        shape = SegmentedButtonDefaults.itemShape(index = index, count = count),
        icon = if (count <= 2) {
            { SegmentedButtonDefaults.Icon(isSelected) }
        } else {
            {}
        },
    ) {
        Text(
            text = stringResource(textRes),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(
                minFontSize = SEGMENT_MIN_FONT_SIZE,
                maxFontSize = MaterialTheme.typography.labelLarge.fontSize,
            ),
        )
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
    PagePreview(title = null, frame = PageFrame.POPOVER, width = VIEW_SORT_POPOVER_WIDTH) {
        ViewSortPageContent(
            state = FileListUiState.TopBar(isSearchExpanded = true, viewType = FileViewType.GRID),
            onAction = {},
        )
    }
}
