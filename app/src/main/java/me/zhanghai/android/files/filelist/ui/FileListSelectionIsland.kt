/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.SelectionCounts

// Островок выделения: плавает внизу по центру, пока отмечен хоть один файл; при выборе нескольких файлов для
// другого приложения (isPersistent) — всегда, «Выбрать» неактивна, пока ничего не отмечено. Сверху слева — что
// отмечено («Выбрано: 2 папки, 5 файлов, 1 ссылка») отдельной строкой, чтобы текст не двигал кнопки; под ним действия
// по важности (selectionBarActions): что не влезло в ряд — в ⋮. OPEN и CREATE — заметная кнопка с текстом,
// «Выбрать все» — переключатель. Выход из режима — «Назад» или кнопка выделения сверху

private val BUTTON_SIZE = 56.dp
private val ICON_SIZE = 32.dp
private val LABEL_TOP_PADDING = 8.dp
private val LABEL_START_PADDING = (BUTTON_SIZE - ICON_SIZE) / 2 + 10.dp // от края иконки первой кнопки
private val LABEL_HEIGHT = 16.dp // высота строки labelMedium
private val BOTTOM_PADDING = 4.dp
private val PRIMARY_BUTTON_WIDTH = 120.dp // оценка кнопки с текстом: под неё освобождается место в ряду
private val ISLAND_PADDING = 8.dp
private val ISLAND_MAX_WIDTH = 640.dp
private val SHAPE = RoundedCornerShape(28.dp)
private val SHADOW_ELEVATION = 6.dp // как у FAB

// Высота островка: под неё FileListContent поднимает последний элемент списка
internal val SELECTION_ISLAND_HEIGHT = LABEL_TOP_PADDING + LABEL_HEIGHT + BUTTON_SIZE + BOTTOM_PADDING

private val PRIMARY_ACTIONS = setOf(FileListSelectionAction.OPEN, FileListSelectionAction.CREATE)

@Composable
internal fun FileListSelectionIsland(
    state: FileListUiState.SelectionBar,
    bottomPadding: Dp, // над нижней панелью или панелью навигации
    startPadding: Dp, // панели навигации сбоку (ландшафт)
    endPadding: Dp,
    onAction: (FileListSelectionAction) -> Unit,
) {
    val margin = dimensionResource(R.dimen.screen_edge_margin)
    val isShown = state.isVisible && (state.count > 0 || state.isPersistent)
    // Уезжает со старыми подписью и кнопками: при снятии последней отметки они уже другие
    val lastShown = remember { arrayOf(state) }
    if (isShown) lastShown[0] = state
    val shownState = lastShown[0]

    // Пустое место слоя не забирает касания: список под ним работает
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = margin + startPadding, end = margin + endPadding, bottom = margin + bottomPadding),
    ) {
        val maxIslandWidth = minOf(maxWidth, ISLAND_MAX_WIDTH)
        AnimatedVisibility(
            visible = isShown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Island(
                state = shownState,
                maxWidth = maxIslandWidth,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun Island(
    state: FileListUiState.SelectionBar,
    maxWidth: Dp,
    onAction: (FileListSelectionAction) -> Unit,
) {
    val primaryAction = state.actions.firstOrNull { it in PRIMARY_ACTIONS }
    val iconActions = state.actions.filter { it !in PRIMARY_ACTIONS }
    val rowWidth = maxWidth - ISLAND_PADDING * 2 - if (primaryAction != null) PRIMARY_BUTTON_WIDTH else 0.dp
    val capacity = (rowWidth / BUTTON_SIZE).toInt().coerceAtLeast(1)
    val (rowActions, menuActions) = if (iconActions.size <= capacity) {
        iconActions to emptyList()
    } else {
        val shownCount = (capacity - 1).coerceAtLeast(0) // одно место — под ⋮
        iconActions.take(shownCount) to iconActions.drop(shownCount)
    }
    val label = stringResource(R.string.file_list_select_description_format, countsText(state.counts))

    Surface(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .testTag("selectionIsland"),
        shape = SHAPE,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = SHADOW_ELEVATION,
    ) {
        Column(modifier = Modifier.padding(start = ISLAND_PADDING, end = ISLAND_PADDING, bottom = BOTTOM_PADDING)) {
            Text(
                text = label,
                modifier = Modifier.padding(start = LABEL_START_PADDING, top = LABEL_TOP_PADDING),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                primaryAction?.let { action ->
                    Button(
                        onClick = { onAction(action) },
                        modifier = Modifier.padding(horizontal = 4.dp),
                        enabled = state.count > 0,
                    ) {
                        Text(stringResource(action.titleRes))
                    }
                }
                rowActions.forEach { action ->
                    IslandButton(
                        iconRes = action.iconRes,
                        descriptionRes = action.titleRes,
                        isChecked = if (action == FileListSelectionAction.SELECT_ALL) state.isAllSelected else null,
                        onClick = { onAction(action) },
                    )
                }
                if (menuActions.isNotEmpty()) {
                    IslandOverflowMenu(menuActions, state.isAllSelected, onAction)
                }
            }
        }
    }
}

// «2 папки, 5 файлов, 1 ссылка»: строки подзаголовка верхней панели, нулевые не показываются; ничего не отмечено
// (островок, который виден всегда) — «0 файлов»
@Composable
private fun countsText(counts: SelectionCounts): String {
    val parts = buildList {
        if (counts.directoryCount > 0) {
            add(
                pluralStringResource(
                    R.plurals.file_list_subtitle_directory_count_format, counts.directoryCount, counts.directoryCount,
                )
            )
        }
        if (counts.fileCount > 0) {
            add(pluralStringResource(R.plurals.file_list_subtitle_file_count_format, counts.fileCount, counts.fileCount))
        }
        if (counts.linkCount > 0) {
            add(pluralStringResource(R.plurals.file_list_select_link_count_format, counts.linkCount, counts.linkCount))
        }
        if (isEmpty()) {
            add(pluralStringResource(R.plurals.file_list_subtitle_file_count_format, 0, 0))
        }
    }
    return parts.joinToString(stringResource(R.string.file_list_subtitle_separator))
}

// Кнопка островка: крупнее кнопок панелей. isChecked — переключатель («Выбрать все»), включённый — на «таблетке»
@Composable
private fun IslandButton(
    @DrawableRes iconRes: Int,
    @StringRes descriptionRes: Int,
    isChecked: Boolean?,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val description = stringResource(descriptionRes)
    val modifier = Modifier
        .size(BUTTON_SIZE)
        .semantics { contentDescription = description }
    val icon = @Composable {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(ICON_SIZE),
        )
    }

    if (isChecked == null) {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            colors = IconButtonDefaults.iconButtonColors(contentColor = colorScheme.onSurface),
        ) {
            icon()
        }
    } else {
        IconToggleButton(
            checked = isChecked,
            onCheckedChange = { onClick() },
            modifier = modifier,
            colors = IconButtonDefaults.iconToggleButtonColors(
                contentColor = colorScheme.onSurface,
                checkedContainerColor = colorScheme.secondaryContainer,
                checkedContentColor = colorScheme.onSecondaryContainer,
            ),
        ) {
            icon()
        }
    }
}

// ⋮ островка: пункты с иконками; «Выбрать все» — с флажком, как переключатель
@Composable
private fun IslandOverflowMenu(
    actions: List<FileListSelectionAction>,
    isAllSelected: Boolean,
    onAction: (FileListSelectionAction) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }

    Box {
        IslandButton(
            iconRes = R.drawable.more_vertical_icon_white_24dp,
            descriptionRes = androidx.appcompat.R.string.abc_action_menu_overflow_description,
            isChecked = null,
            onClick = { isExpanded = true },
        )
        DropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
        ) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(stringResource(action.titleRes)) },
                    onClick = {
                        isExpanded = false
                        onAction(action)
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(action.iconRes),
                            contentDescription = null,
                        )
                    },
                    trailingIcon = if (action == FileListSelectionAction.SELECT_ALL) {
                        { Checkbox(checked = isAllSelected, onCheckedChange = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
