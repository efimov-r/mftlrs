/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.integerResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.data.PickOptions

// Верхняя панель главного экрана — перенос CrossfadeSubtitleToolbar и menu/file_list.xml; поверх неё —
// панель выделения, перенос OverlayToolbarActionMode с menu/file_list_select.xml и file_list_pick.xml

internal val TITLE_START = 72.dp // contentInsetStartWithNavigation тулбара; нужен и нижней панели
private val SUBTITLE_SIZE = 12.sp // TextAppearance.AppCompat.Widget.ActionBar.Subtitle.Small, там 12dp
// Действия островка выделения (FileListSelectionIsland): кнопки в ряд, что не влезло — в ⋮. OPEN и CREATE
// (выбор файла для другого приложения) — заметная кнопка с текстом
internal enum class FileListSelectionAction(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
) {
    OPEN(R.string.select, R.drawable.check_icon_control_normal_24dp),
    CREATE(R.string.save, R.drawable.save_icon_control_normal_24dp),
    CUT(R.string.cut, R.drawable.cut_icon_control_normal_24dp),
    COPY(R.string.copy, R.drawable.copy_icon_control_normal_24dp),
    COPY_EXTRACT(R.string.file_list_select_action_extract, R.drawable.extract_icon_control_normal_24dp), // «Копировать» для файлов в архиве
    DELETE(R.string.delete, R.drawable.delete_icon_control_normal_24dp),
    EXTRACT(R.string.file_list_select_action_extract, R.drawable.extract_icon_control_normal_24dp),
    ARCHIVE(R.string.file_list_select_action_archive, R.drawable.archive_icon_control_normal_24dp),
    SHARE(R.string.share, R.drawable.share_icon_control_normal_24dp),
    SELECT_ALL(R.string.select_all, R.drawable.select_all_icon_control_normal_24dp),
}

// Пункты меню панели, вместо id из menu/file_list.xml
internal enum class FileListTopBarAction {
    CREATE_FILE,
    CREATE_DIRECTORY,
    VIEW_LIST,
    VIEW_GRID,
    SORT_BY_NAME,
    SORT_BY_TYPE,
    SORT_BY_SIZE,
    SORT_BY_LAST_MODIFIED,
    SORT_ORDER_ASCENDING,
    SORT_DIRECTORIES_FIRST,
    VIEW_SORT_PATH_SPECIFIC,
    NEW_TASK,
    NAVIGATE_TO,
    REFRESH,
    SELECT, // включить режим выбора
    SELECT_ALL,
    SHOW_HIDDEN_FILES,
    COPY_PATH,
    OPEN_IN_TERMINAL,
    ADD_BOOKMARK,
    CREATE_SHORTCUT,
}

// Заголовок экрана по режиму выбора; его же фрагмент ставит заголовком Activity
@Composable
internal fun fileListTitle(pickOptions: PickOptions?): String {
    if (pickOptions == null) return stringResource(R.string.file_list_title)

    val count = if (pickOptions.allowMultiple) Int.MAX_VALUE else 1
    return when (pickOptions.mode) {
        PickOptions.Mode.OPEN_FILE -> pluralStringResource(R.plurals.file_list_title_open_file, count)
        PickOptions.Mode.CREATE_FILE -> stringResource(R.string.file_list_title_create_file)
        PickOptions.Mode.OPEN_DIRECTORY -> pluralStringResource(R.plurals.file_list_title_open_directory, count)
    }
}

// «Загрузка…», «Ошибка», «N папок, M файлов» или «Пусто», как FileListFragment.getSubtitle
@Composable
private fun subtitleText(subtitle: FileListUiState.Subtitle?): String =
    when (subtitle) {
        null -> ""
        FileListUiState.Subtitle.Loading -> stringResource(R.string.loading)
        FileListUiState.Subtitle.Error -> stringResource(R.string.error)
        is FileListUiState.Subtitle.Counts -> {
            val directories = subtitle.directoryCount
            val files = subtitle.fileCount
            val directoriesText = if (directories > 0) {
                pluralStringResource(R.plurals.file_list_subtitle_directory_count_format, directories, directories)
            } else {
                null
            }
            val filesText = if (files > 0) {
                pluralStringResource(R.plurals.file_list_subtitle_file_count_format, files, files)
            } else {
                null
            }
            when {
                directoriesText != null && filesText != null ->
                    directoriesText + stringResource(R.string.file_list_subtitle_separator) + filesText
                directoriesText != null -> directoriesText
                filesText != null -> filesText
                else -> stringResource(R.string.empty)
            }
        }
    }

// Верхняя панель; в режиме выбора не меняется, кроме кнопки выделения — она включённая. Действия над
// отмеченными — в FileListSelectionIsland внизу
@Composable
internal fun FileListTopBar(
    state: FileListUiState.TopBar,
    onSearchExpand: () -> Unit,
    onSearchCollapse: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    isViewSortOpen: Boolean,
    onViewSortOpenChange: (Boolean) -> Unit,
    onAction: (FileListTopBarAction) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val viewSortButton = @Composable {
        ViewSortButton(
            state = state,
            isPanelOpen = isViewSortOpen,
            onPanelOpenChange = {
                if (it) focusManager.clearFocus() // клавиатура поиска закрыла бы панель
                onViewSortOpenChange(it)
            },
            onAction = onAction,
        )
    }
    // При выборе нескольких файлов для другого приложения режим выбора включён всегда — кнопка не нужна
    val isSelectionToggleVisible =
        (state.canSelectMultiple || state.isSelectionMode) && state.pickOptions?.allowMultiple != true
    val selectionToggle = @Composable {
        SelectionToggle(
            isChecked = state.isSelectionMode,
            onClick = { onAction(FileListTopBarAction.SELECT) },
        )
    }

    // Режим выбора в поиске: клавиатура не нужна и закрыла бы островок
    LaunchedEffect(state.isSelectionMode) {
        if (state.isSelectionMode) focusManager.clearFocus()
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = dimensionResource(R.dimen.file_list_toolbar_padding_start),
                end = dimensionResource(R.dimen.file_list_toolbar_padding_end_with_overflow),
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.isSearchExpanded) {
            BarIcon(
                iconRes = androidx.appcompat.R.drawable.abc_ic_ab_back_material,
                descriptionRes = androidx.appcompat.R.string.abc_toolbar_collapse_description,
                onClick = onSearchCollapse,
            )
            SearchField(
                initialQuery = state.searchQuery,
                onQueryChange = onSearchQueryChange,
                onSubmit = onSearchSubmit,
                modifier = Modifier.weight(1f),
            )
            if (isSelectionToggleVisible) {
                selectionToggle()
            }
            viewSortButton()
        } else {
            // Без значка слева заголовок — у края экрана с обычным отступом
            Title(
                title = fileListTitle(state.pickOptions),
                subtitle = subtitleText(state.subtitle),
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = dimensionResource(R.dimen.screen_edge_margin) -
                            dimensionResource(R.dimen.file_list_toolbar_padding_start),
                    ),
            )
            CreateButton(state.pickOptions, onAction)
            BarIcon(
                iconRes = R.drawable.search_icon_control_normal_24dp,
                descriptionRes = R.string.search,
                onClick = onSearchExpand,
            )
            if (isSelectionToggleVisible) {
                selectionToggle()
            }
            viewSortButton()
        }
        // В режиме выбора файлов и при выборе одного файла, папки или места сохранения для другого приложения в ⋮
        // осталось бы одно «Обновить» — вместо меню сразу кнопка
        if (state.isSelectionMode || !state.canSelectMultiple) {
            BarIcon(
                iconRes = R.drawable.refresh_icon_control_normal_24dp,
                descriptionRes = R.string.refresh,
                onClick = { onAction(FileListTopBarAction.REFRESH) },
            )
        } else {
            OverflowMenu(state, onAction)
        }
    }
}

// Кнопка режима выбора: включённая — на «таблетке» secondaryContainer. Видна, если можно выбрать несколько
// или режим уже включён (выбор одного файла для другого приложения — «Выбрать» в меню файла)
@Composable
private fun SelectionToggle(
    isChecked: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val description = stringResource(R.string.select)

    IconToggleButton(
        checked = isChecked,
        onCheckedChange = { onClick() },
        modifier = Modifier.semantics { contentDescription = description },
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = colorScheme.onSurface,
            checkedContainerColor = colorScheme.secondaryContainer,
            checkedContentColor = colorScheme.onSecondaryContainer,
        ),
    ) {
        Icon(
            painter = painterResource(R.drawable.check_box_icon_control_normal_24dp),
            contentDescription = null,
        )
    }
}

@Composable
private fun Title(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
        )
        // Подзаголовок сменяется через затухание, как в CrossfadeSubtitleToolbar
        Crossfade(
            targetState = subtitle,
            animationSpec = tween(durationMillis = integerResource(android.R.integer.config_shortAnimTime)),
            label = "subtitle",
        ) { text ->
            if (text.isNotEmpty()) {
                Text(
                    text = text,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = SUBTITLE_SIZE),
                )
            }
        }
    }
}

// Поле поиска вместо SearchView: подсказка, крестик очистки, Enter — поиск сразу
@Composable
private fun SearchField(
    initialQuery: String,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fieldState = rememberTextFieldState(initialQuery, TextRange(initialQuery.length))
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    val focusRequester = remember { FocusRequester() }
    val textStyle = MaterialTheme.typography.bodyLarge

    LaunchedEffect(Unit) { focusRequester.requestFocus() } // как SearchView при раскрытии
    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }
            .drop(1) // начальный текст — не изменение
            .collect { currentOnQueryChange(it) }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            state = fieldState,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp)
                .focusRequester(focusRequester),
            textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { onSubmit(fieldState.text.toString()) },
            decorator = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (fieldState.text.isEmpty()) {
                        Text(
                            text = stringResource(androidx.appcompat.R.string.abc_search_hint),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            style = textStyle,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (fieldState.text.isNotEmpty()) {
            BarIcon(
                iconRes = R.drawable.close_icon_control_normal_24dp,
                descriptionRes = androidx.appcompat.R.string.abc_searchview_description_clear,
                onClick = { fieldState.clearText() },
            )
        }
    }
}

// Создание в текущей папке. Обычно — «+» с меню «Файл», «Папка». При выборе папки и сохранении файла для другого
// приложения — сразу «Новая папка»: новая папка бывает нужна, пустой файл — нет (имя сохраняемого вводится внизу).
// При выборе файлов — ничего: новый пустой файл или папку другому приложению не отдать
@Composable
private fun CreateButton(
    pickOptions: PickOptions?,
    onAction: (FileListTopBarAction) -> Unit,
) {
    when (pickOptions?.mode) {
        null -> CreateMenu(onAction)
        PickOptions.Mode.OPEN_DIRECTORY, PickOptions.Mode.CREATE_FILE ->
            BarIcon(
                iconRes = R.drawable.create_new_folder_icon_control_normal_24dp,
                descriptionRes = R.string.file_create_directory_title,
                onClick = { onAction(FileListTopBarAction.CREATE_DIRECTORY) },
            )
        PickOptions.Mode.OPEN_FILE -> {}
    }
}

// «+»: меню «Файл», «Папка»
@Composable
private fun CreateMenu(onAction: (FileListTopBarAction) -> Unit) {
    var isExpanded by remember { mutableStateOf(false) }

    fun select(action: FileListTopBarAction) {
        isExpanded = false
        onAction(action)
    }

    Box {
        BarIcon(
            iconRes = R.drawable.add_icon_white_24dp,
            descriptionRes = R.string.file_list_action_create,
            onClick = { isExpanded = true },
        )
        DropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
        ) {
            IconItem(R.string.file_list_action_create_file, R.drawable.file_icon_white_24dp) {
                select(FileListTopBarAction.CREATE_FILE)
            }
            IconItem(R.string.file_list_action_create_directory, R.drawable.directory_icon_white_24dp) {
                select(FileListTopBarAction.CREATE_DIRECTORY)
            }
        }
    }
}

// «Вид и сортировка»: кнопка и, в широком окне, всплывающая панель у неё. Нижнюю панель узкого окна ставит
// FileListRoot — FileListViewSortPanel.kt
@Composable
private fun ViewSortButton(
    state: FileListUiState.TopBar,
    isPanelOpen: Boolean,
    onPanelOpenChange: (Boolean) -> Unit,
    onAction: (FileListTopBarAction) -> Unit,
) {
    Box {
        BarIcon(
            iconRes = R.drawable.sort_icon_control_normal_24dp,
            descriptionRes = R.string.file_list_action_view_sort,
            onClick = { onPanelOpenChange(true) },
        )
        if (LocalConfiguration.current.isPersistentNavigation) {
            FileListViewSortPopover(
                expanded = isPanelOpen,
                state = state,
                onAction = onAction,
                onDismissRequest = { onPanelOpenChange(false) },
            )
        }
    }
}

// Меню ⋮, только вне режима выбора. Без «Вверх» (то же, что «Назад»), «Поделиться» папкой (её — из меню
// папки) и «Показывать скрытые» (он в «Вид и сортировка»). Действия с текущей папкой скрыты в поиске — они не
// про результаты — и в выборе для другого приложения; «Перейти к…» — в поиске (переход сбросил бы результаты)
// и в выборе для другого приложения (там открывается последняя папка выбора)
@Composable
private fun OverflowMenu(
    state: FileListUiState.TopBar,
    onAction: (FileListTopBarAction) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }
    val isDirectoryActionsVisible = state.pickOptions == null && !state.isSearchExpanded

    fun select(action: FileListTopBarAction) {
        isExpanded = false
        onAction(action)
    }

    Box {
        // Описание — как у ⋮ AppCompat: по нему кнопку находят UI-тесты
        BarIcon(
            iconRes = R.drawable.more_vertical_icon_white_24dp,
            descriptionRes = androidx.appcompat.R.string.abc_action_menu_overflow_description,
            onClick = { isExpanded = true },
        )
        DropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
        ) {
            if (isDirectoryActionsVisible) {
                TextItem(R.string.file_list_action_new_task) { select(FileListTopBarAction.NEW_TASK) }
            }
            if (state.canNavigateTo) {
                TextItem(R.string.file_list_action_navigate_to) { select(FileListTopBarAction.NAVIGATE_TO) }
            }
            TextItem(R.string.refresh) { select(FileListTopBarAction.REFRESH) }
            // Вход в режим выбора сразу со всеми; в режиме «Выбрать все» — в островке
            if (state.canSelectMultiple) {
                TextItem(R.string.select_all) { select(FileListTopBarAction.SELECT_ALL) }
            }
            if (isDirectoryActionsVisible) {
                TextItem(R.string.file_list_action_copy_path) { select(FileListTopBarAction.COPY_PATH) }
                if (state.isLinuxPath) { // архив, сеть, SAF терминал не откроет
                    TextItem(R.string.file_list_action_open_in_terminal) { select(FileListTopBarAction.OPEN_IN_TERMINAL) }
                }
                TextItem(R.string.file_list_action_add_bookmark) { select(FileListTopBarAction.ADD_BOOKMARK) }
                TextItem(R.string.file_list_action_create_shortcut) { select(FileListTopBarAction.CREATE_SHORTCUT) }
            }
        }
    }
}

@Composable
private fun TextItem(
    @StringRes textRes: Int,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(textRes)) },
        onClick = onClick,
    )
}

@Composable
private fun IconItem(
    @StringRes textRes: Int,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(textRes)) },
        onClick = onClick,
        leadingIcon = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
            )
        },
    )
}

// Иконка панели: цвет — ?colorControlNormal темы панели (textColorPrimary, то есть onSurface); недоступная —
// с прозрачностью 0,38, как неактивный пункт меню. Нужна и нижней панели. Описание — на самой кнопке:
// у неактивной описание иконки не сливается в узел кнопки, и тест видит иконку активной
@Composable
internal fun BarIcon(
    @DrawableRes iconRes: Int,
    @StringRes descriptionRes: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurface
    val description = stringResource(descriptionRes)

    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = description },
        enabled = enabled,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (enabled) color else color.copy(alpha = 0.38f),
        )
    }
}
