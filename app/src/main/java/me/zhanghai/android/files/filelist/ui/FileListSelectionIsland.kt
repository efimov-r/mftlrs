/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.SelectionCounts
import me.zhanghai.android.files.ui.compose.MftlrsButton
import me.zhanghai.android.files.ui.compose.MftlrsDropdownMenu
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsIconToggleButton
import me.zhanghai.android.files.ui.compose.MftlrsMenuItem
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_FLOATING

// Островок выделения: плавает внизу по центру, пока включён режим выбора, и без отметок — «Ничего не выбрано» и
// «Выбрать все»; «Выбрать» («Сохранить») неактивна, пока ничего не отмечено. Сверху слева — что
// отмечено («Выбрано: 2 папки, 5 файлов, 1 ссылка») отдельной строкой, чтобы текст не двигал кнопки; под ним действия
// по важности (selectionBarActions), ряд по центру: что не влезло в ряд — в ⋮. OPEN и CREATE — заметная кнопка с текстом,
// «Выбрать все» — переключатель. Выход из режима — «Назад» или кнопка выделения сверху

internal val ISLAND_BUTTON_SIZE = 56.dp // и ряд значков в меню файла (FileListItems)
internal val ISLAND_ICON_SIZE = 32.dp
private val LABEL_TOP_PADDING = 8.dp
private val LABEL_START_PADDING = (ISLAND_BUTTON_SIZE - ISLAND_ICON_SIZE) / 2 + 10.dp // от края иконки первой кнопки
private val LABEL_HEIGHT = 16.dp // высота строки labelMedium
private val BOTTOM_PADDING = 4.dp
private val PRIMARY_BUTTON_WIDTH = 120.dp // оценка кнопки с текстом: под неё освобождается место в ряду
private val ISLAND_PADDING = 8.dp
private val ISLAND_MAX_WIDTH = 640.dp
private val SHADOW_SPACE = 12.dp // запас буфера прозрачности под тень MFTLRS_ELEVATION_FLOATING; меньше screen_edge_margin

// Высота островка: под неё FileListContent поднимает последний элемент списка
internal val SELECTION_ISLAND_HEIGHT = LABEL_TOP_PADDING + LABEL_HEIGHT + ISLAND_BUTTON_SIZE + BOTTOM_PADDING

private val PRIMARY_ACTIONS = setOf(FileListSelectionAction.OPEN, FileListSelectionAction.CREATE)

// Порядок кнопок в ряду — как в selectionBarActions; каждая кнопка анимируется на своём месте
private val ROW_ORDER = listOf(
    FileListSelectionAction.OPEN,
    FileListSelectionAction.CREATE,
    FileListSelectionAction.CUT,
    FileListSelectionAction.COPY,
    FileListSelectionAction.DELETE,
    FileListSelectionAction.SHARE,
    FileListSelectionAction.ARCHIVE,
    FileListSelectionAction.EXTRACT,
    FileListSelectionAction.CREATE_LINK,
    FileListSelectionAction.SELECT_ALL,
)
private val BUTTON_ENTER = expandHorizontally(expandFrom = Alignment.Start) + fadeIn()
private val BUTTON_EXIT = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()

@Composable
internal fun FileListSelectionIsland(
    state: FileListUiState.SelectionBar,
    bottomPadding: Dp, // над нижней панелью или панелью навигации
    startPadding: Dp, // панели навигации сбоку (ландшафт)
    endPadding: Dp,
    onAction: (FileListSelectionAction) -> Unit,
) {
    val margin = dimensionResource(R.dimen.screen_edge_margin)
    val isShown = state.isVisible
    // Уезжает со старыми подписью и кнопками: при снятии последней отметки они уже другие
    val lastShown = remember { arrayOf(state) }
    if (isShown) lastShown[0] = state
    val shownState = lastShown[0]

    // Пустое место слоя не забирает касания: список под ним работает. Отступы — за вычетом запаса под тень (ниже)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = margin + startPadding - SHADOW_SPACE,
                end = margin + endPadding - SHADOW_SPACE,
                bottom = margin + bottomPadding - SHADOW_SPACE,
            ),
    ) {
        val maxIslandWidth = minOf(maxWidth - SHADOW_SPACE * 2, ISLAND_MAX_WIDTH)
        // fadeIn/fadeOut рисуют содержимое в буфер его размера: был бы по островку — тень обрезана до конца анимации и в
        // последнем кадре возникает рывком (gotchas.md). Островок — с запасом SHADOW_SPACE вокруг: тень целиком и гаснет
        // вместе с ним. Без буфера (ModulateAlpha, как у FAB) тень не гаснет, а внутренний фон островка просвечивает
        // отдельным прямоугольником
        AnimatedVisibility(
            visible = isShown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Box(modifier = Modifier.padding(SHADOW_SPACE)) {
                Island(
                    state = shownState,
                    maxWidth = maxIslandWidth,
                    onAction = onAction,
                )
            }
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
    val capacity = (rowWidth / ISLAND_BUTTON_SIZE).toInt().coerceAtLeast(1)
    val (rowActions, menuActions) = if (iconActions.size <= capacity) {
        iconActions to emptyList()
    } else {
        val shownCount = (capacity - 1).coerceAtLeast(0) // одно место — под ⋮
        iconActions.take(shownCount) to iconActions.drop(shownCount)
    }
    val label = if (state.count == 0) {
        stringResource(R.string.file_list_select_nothing)
    } else {
        stringResource(R.string.file_list_select_description_format, selectionCountsText(state.counts))
    }
    val shownActions = buildSet {
        primaryAction?.let { add(it) }
        addAll(rowActions)
    }

    Surface(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .testTag("selectionIsland"),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = MFTLRS_ELEVATION_FLOATING,
    ) {
        // Ряд по центру: когда надпись шире ряда (одна-две кнопки), кнопки не прижаты влево
        Column(
            modifier = Modifier.padding(start = ISLAND_PADDING, end = ISLAND_PADDING, bottom = BOTTOM_PADDING),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                modifier = Modifier
                    .align(Alignment.Start)
                    .animateContentSize() // ширина меняется плавно, текст — сразу
                    .padding(start = LABEL_START_PADDING, top = LABEL_TOP_PADDING, end = LABEL_START_PADDING),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
            )
            // Все возможные кнопки в постоянном порядке, каждая появляется и исчезает на своём месте: новые
            // расширяются от нуля, соседи разъезжаются (островок по центру, «Выбрать все» справа отъезжает вправо).
            // Ушедшая в ⋮ кнопка схлопывается, ⋮ проявляется
            Row(verticalAlignment = Alignment.CenterVertically) {
                ROW_ORDER.forEach { action ->
                    AnimatedVisibility(
                        visible = action in shownActions,
                        enter = BUTTON_ENTER,
                        exit = BUTTON_EXIT,
                    ) {
                        if (action in PRIMARY_ACTIONS) {
                            MftlrsButton(
                                onClick = { onAction(action) },
                                modifier = Modifier.padding(horizontal = 4.dp),
                                enabled = state.count > 0,
                            ) {
                                Text(stringResource(action.titleRes))
                            }
                        } else {
                            val isSelectAll = action == FileListSelectionAction.SELECT_ALL
                            IslandButton(
                                iconRes = if (isSelectAll && state.isAllSelected) {
                                    R.drawable.select_all_checked_icon_control_normal_24dp
                                } else {
                                    action.iconRes
                                },
                                descriptionRes = action.titleRes,
                                isChecked = if (isSelectAll) state.isAllSelected else null,
                                onClick = { onAction(action) },
                            )
                        }
                    }
                }
                // Пункты на момент скрытия: пока ⋮ схлопывается, меню у неё не пустое
                val lastMenuActions = remember { arrayOf(menuActions) }
                if (menuActions.isNotEmpty()) lastMenuActions[0] = menuActions
                AnimatedVisibility(
                    visible = menuActions.isNotEmpty(),
                    enter = BUTTON_ENTER,
                    exit = BUTTON_EXIT,
                ) {
                    IslandOverflowMenu(lastMenuActions[0], state.isAllSelected, onAction)
                }
            }
        }
    }
}

// «2 папки, 5 файлов, 1 ссылка»: строки подзаголовка верхней панели, нулевые не показываются. И в окне «Удалить»
@Composable
internal fun selectionCountsText(counts: SelectionCounts): String {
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
    }
    return parts.joinToString(stringResource(R.string.file_list_subtitle_separator))
}

// Кнопка островка: крупнее кнопок панелей. isChecked — переключатель («Выбрать все»), включённый — значок цвета
// primary без фона, как кнопка выделения сверху
@Composable
private fun IslandButton(
    @DrawableRes iconRes: Int,
    @StringRes descriptionRes: Int,
    isChecked: Boolean?,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val description = stringResource(descriptionRes)
    val modifier = Modifier.size(ISLAND_BUTTON_SIZE)
    val icon = @Composable {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(ISLAND_ICON_SIZE),
        )
    }

    if (isChecked == null) {
        MftlrsIconButton(
            onClick = onClick,
            label = description,
            modifier = modifier,
            colors = IconButtonDefaults.iconButtonColors(contentColor = colorScheme.onSurface),
        ) {
            icon()
        }
    } else {
        MftlrsIconToggleButton(
            checked = isChecked,
            onCheckedChange = { onClick() },
            label = description,
            modifier = modifier,
            colors = IconButtonDefaults.iconToggleButtonColors(
                contentColor = colorScheme.onSurface,
                checkedContainerColor = Color.Transparent,
                checkedContentColor = colorScheme.primary,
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
        MftlrsDropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
        ) {
            actions.forEach { action ->
                MftlrsMenuItem(
                    textRes = action.titleRes,
                    iconRes = action.iconRes,
                    onClick = {
                        isExpanded = false
                        onAction(action)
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
