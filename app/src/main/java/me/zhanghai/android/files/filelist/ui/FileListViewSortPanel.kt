/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SingleChoiceSegmentedButtonRowScope
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.graphics.Insets
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.settings.FileSortOptions.By
import me.zhanghai.android.files.settings.FileSortOptions.Order
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.ui.compose.MftlrsBottomSheet

// «Вид и сортировка»: панель, которая не закрывается при выборе — изменения видны в списке сразу. Окно уже
// 600 dp (isPersistentNavigation) — нижняя панель, шире — всплывающая панель у кнопки. Флаг «открыто» один
// на оба вида (FileListRoot): при смене ширины окна панель переезжает, а не закрывается

private const val SHEET_SCRIM_ALPHA = 0.12f // слабее обычного: список за панелью должен быть виден
private const val POPOVER_ENTER_MILLIS = 120
private const val POPOVER_EXIT_MILLIS = 75

private val POPOVER_WIDTH = 360.dp
private val POPOVER_MARGIN = 8.dp // от краёв окна
private val POPOVER_ELEVATION = 3.dp // как у меню M3
private val HORIZONTAL_PADDING = 16.dp
private val ITEM_MIN_HEIGHT = 48.dp
private val SEGMENT_MIN_FONT_SIZE = 11.sp

private const val TAG = "viewSortPanel"

// Нижняя панель: в узком окне. Ставить в FileListRoot после остальных BackHandler — «Назад» закрывает её первой
@Composable
internal fun FileListViewSortSheet(
    visible: Boolean,
    state: FileListUiState.TopBar,
    windowInsets: Insets, // px
    onAction: (FileListTopBarAction) -> Unit,
    onDismissRequest: () -> Unit,
) {
    MftlrsBottomSheet(
        visible = visible,
        onDismissRequest = onDismissRequest,
        windowInsets = windowInsets,
        scrimAlpha = SHEET_SCRIM_ALPHA,
    ) {
        ViewSortContent(
            state = state,
            onAction = onAction,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
    }
}

// Всплывающая панель у кнопки: в широком окне. Клик мимо, «Назад» и Esc закрывают
@Composable
internal fun FileListViewSortPopover(
    expanded: Boolean,
    state: FileListUiState.TopBar,
    onAction: (FileListTopBarAction) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = expanded
    if (!transitionState.currentState && !transitionState.targetState) return

    val density = LocalDensity.current
    val positionProvider = remember(density) {
        PopoverPositionProvider(with(density) { POPOVER_MARGIN.roundToPx() })
    }
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp - POPOVER_MARGIN * 2

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = transitionState,
            enter = fadeIn(tween(POPOVER_ENTER_MILLIS)) +
                scaleIn(tween(POPOVER_ENTER_MILLIS), initialScale = 0.8f, transformOrigin = TransformOrigin(1f, 0f)),
            exit = fadeOut(tween(POPOVER_EXIT_MILLIS)) +
                scaleOut(tween(POPOVER_EXIT_MILLIS), targetScale = 0.8f, transformOrigin = TransformOrigin(1f, 0f)),
        ) {
            Surface(
                modifier = Modifier
                    .width(POPOVER_WIDTH)
                    .heightIn(max = maxHeight),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = POPOVER_ELEVATION,
            ) {
                ViewSortContent(
                    state = state,
                    onAction = onAction,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(top = 16.dp),
                )
            }
        }
    }
}

// Под кнопкой, правым краем к ней; не выходит за окно
private class PopoverPositionProvider(private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = windowSize.width - popupContentSize.width - margin
        val maxY = windowSize.height - popupContentSize.height - margin
        val x = (anchorBounds.right - popupContentSize.width).coerceAtMost(maxX).coerceAtLeast(margin)
        val y = anchorBounds.bottom.coerceAtMost(maxY).coerceAtLeast(margin)
        return IntOffset(x, y)
    }
}

// Вид и способ сортировки — ряды сегментов; флажки — переключатели. В поиске — только вид, «Сначала папки»
// выдачи и «Показывать скрытые»: выдача не сортируется. «Показывать скрытые» — для всего приложения, за разделителем
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ViewSortContent(
    state: FileListUiState.TopBar,
    onAction: (FileListTopBarAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sortOptions = state.sortOptions
    val isSearch = state.isSearchExpanded
    val isDirectoriesFirst = if (isSearch) state.isSearchDirectoriesFirst else sortOptions.isDirectoriesFirst

    Column(
        modifier = modifier
            .semantics { testTagsAsResourceId = true } // панель — вне FileListScreen, popover — в своём окне
            .testTag(TAG)
            .padding(bottom = 8.dp),
    ) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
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
