/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.integerResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.storage.formatFree
import me.zhanghai.android.files.terminal.Termux
import me.zhanghai.android.files.ui.compose.MftlrsBareTextField
import me.zhanghai.android.files.ui.compose.MftlrsDropdownMenu
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsIconToggleButton
import me.zhanghai.android.files.ui.compose.MftlrsMenuItem
import me.zhanghai.android.files.ui.compose.MftlrsRefreshButton
import me.zhanghai.android.files.ui.page.MftlrsPageAnchor
import me.zhanghai.android.files.ui.page.mftlrsPageAnchor
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA

// Верхняя панель главного экрана — перенос CrossfadeSubtitleToolbar и menu/file_list.xml; поверх неё —
// панель выделения, перенос OverlayToolbarActionMode с menu/file_list_select.xml и file_list_pick.xml

internal val TITLE_START = 72.dp // contentInsetStartWithNavigation тулбара; нужен и нижней панели
private val TITLE_SIZE = 20.sp // titleLarge — 22 sp: влезает больше имени хранилища (владелец, 2026-12-11)
private val SUBTITLE_SIZE = 12.sp // TextAppearance.AppCompat.Widget.ActionBar.Subtitle.Small, там 12dp
private val SUBTITLE_ICON_SIZE = 14.dp // значок архива перед именем во второй строке: по высоте с текстом 12 sp
private val SUBTITLE_ICON_PADDING_END = 4.dp

// Действия островка выделения (FileListSelectionPart): кнопки в ряд, что не влезло — в ⋮. OPEN и CREATE
// (выбор файла для другого приложения) — заметная кнопка с текстом
internal enum class FileListSelectionAction(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
) {
    OPEN(R.string.select, R.drawable.check_icon_control_normal_24dp),
    CREATE(R.string.save, R.drawable.save_icon_control_normal_24dp),
    CUT(R.string.cut, R.drawable.cut_icon_control_normal_24dp),
    COPY(R.string.copy, R.drawable.copy_icon_control_normal_24dp),
    DELETE(R.string.delete, R.drawable.delete_icon_control_normal_24dp),
    EXTRACT(R.string.file_list_select_action_extract, R.drawable.extract_icon_control_normal_24dp),
    ARCHIVE(R.string.file_list_select_action_archive, R.drawable.archive_icon_control_normal_24dp),
    SHARE(R.string.share, R.drawable.share_icon_control_normal_24dp),
    SELECT_ALL(R.string.select_all, R.drawable.select_all_icon_control_normal_24dp),
    CREATE_LINK(R.string.file_item_action_create_symbolic_link, R.drawable.add_link_icon_control_normal_24dp),
}

// Пункты меню панели, вместо id из menu/file_list.xml
internal enum class FileListTopBarAction {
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
    STOP_REFRESH, // тап по крутящемуся «Обновить»: стоп поиска или перечитывания папки
    SELECT, // включить режим выбора
    SHOW_HIDDEN_FILES,
    COPY_PATH,
    OPEN_IN_TERMUX,
    ARCHIVE_NAME_ENCODING, // архив, в котором кодировка имён не указана
    ADD_BOOKMARK,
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
        PickOptions.Mode.OPEN_ANY -> stringResource(R.string.file_list_title_open_link_target)
    }
}

// Верхняя панель; в режиме выбора не меняется, кроме кнопки выделения — она включённая. Действия над
// отмеченными — в FileListSelectionPart внизу. Заголовок — хранилище открытой папки (storageName — как первая
// крошка), под ним его место, внутри архива вместо места — значок архива и его имя; при выборе для другого приложения
// — заголовок режима, хранилище под ним (владелец, 2026-12-11)
@Composable
internal fun FileListTopBar(
    state: FileListUiState.TopBar,
    storageName: String?,
    archiveName: String?, // открытая папка — внутри этого архива

    onSearchExpand: () -> Unit,
    onSearchCollapse: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    viewSortAnchor: MftlrsPageAnchor, // в широком окне «Вид и сортировка» — у кнопки
    onViewSortOpen: () -> Unit, // окно «Вид и сортировка» (filelist/ui/page/ViewSortPage)
    onCreate: (directoryOnly: Boolean) -> Unit, // «+» или «Новая папка» при выборе папки и сохранении
    onAction: (FileListTopBarAction) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val viewSortButton = @Composable {
        Box(modifier = Modifier.mftlrsPageAnchor(viewSortAnchor)) {
            BarIcon(
                iconRes = R.drawable.sort_icon_control_normal_24dp,
                descriptionRes = R.string.file_list_action_view_sort,
                onClick = {
                    focusManager.clearFocus() // клавиатура поиска закрыла бы панель
                    onViewSortOpen()
                },
            )
        }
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
                requestFocus = state.isSearchFocusRequested,
                onQueryChange = onSearchQueryChange,
                onSubmit = onSearchSubmit,
                modifier = Modifier.weight(1f),
            )
            if (isSelectionToggleVisible) {
                selectionToggle()
            }
            viewSortButton()
        } else {
            val context = LocalContext.current
            val pickOptions = state.pickOptions
            val title: String
            val subtitle: TitleSubtitle?
            if (pickOptions != null) {
                title = fileListTitle(pickOptions)
                subtitle = storageName?.let { TitleSubtitle(it) }
            } else {
                title = storageName ?: stringResource(R.string.file_list_title)
                subtitle = when {
                    // В архив не пишут — место хранилища здесь не нужно, а архив, когда его крошка уехала, не видно
                    archiveName != null -> TitleSubtitle(archiveName, R.drawable.file_archive_icon)
                    // Место ещё не пришло — пустая строка: заголовок не прыгает
                    state.hasStorageSpace -> TitleSubtitle(state.storageSpace?.formatFree(context).orEmpty())
                    else -> null
                }
            }
            // Без значка слева заголовок — у края экрана с обычным отступом
            Title(
                title = title,
                subtitle = subtitle,
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = dimensionResource(R.dimen.screen_edge_margin) -
                            dimensionResource(R.dimen.file_list_toolbar_padding_start),
                    ),
            )
            CreateButton(state.pickOptions, onCreate)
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
        // ⋮ — только на обычном экране (и с буфером). В режиме выбора, поиске и при выборе для другого приложения в
        // нём осталось бы одно «Обновить» — вместо меню сразу кнопка (TopBar.isRefreshInTopBar)
        if (state.isRefreshInTopBar) {
            // Работу обновления и поиска показывает сам значок: крутится, тап — стоп (decisions.md)
            MftlrsRefreshButton(
                isWorking = state.isRefreshRunning,
                onRefresh = { onAction(FileListTopBarAction.REFRESH) },
                onStop = { onAction(FileListTopBarAction.STOP_REFRESH) },
                stopLabel = stringResource(R.string.stop),
                tint = MaterialTheme.colorScheme.onSurface, // как BarIcon
            )
        } else {
            OverflowMenu(state, onAction)
        }
    }
}

// Кнопка режима выбора: выключенная — пустой квадрат, включённая — квадрат с галочкой цвета primary, без фона.
// Видна, если можно выбрать несколько или режим уже включён (выбор одного файла для другого приложения — «Выбрать» в
// меню файла)
@Composable
private fun SelectionToggle(
    isChecked: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val description = stringResource(R.string.select)

    MftlrsIconToggleButton(
        checked = isChecked,
        onCheckedChange = { onClick() },
        label = description,
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = colorScheme.onSurface,
            checkedContainerColor = Color.Transparent,
            checkedContentColor = colorScheme.primary,
        ),
    ) {
        Icon(
            painter = painterResource(
                if (isChecked) {
                    R.drawable.check_box_icon_control_normal_24dp
                } else {
                    R.drawable.check_box_outline_blank_icon_control_normal_24dp
                }
            ),
            contentDescription = null,
        )
    }
}

// Вторая строка заголовка; iconRes — значок перед текстом, цвета текста
private data class TitleSubtitle(
    val text: String,
    @DrawableRes val iconRes: Int? = null,
)

// Последняя непустая вторая строка: пока строка уходит, она видна (null уже пришёл)
private class TitleSubtitleHolder {
    var value: TitleSubtitle? = null
}

// subtitle: null — без второй строки, заголовок по центру; text "" — строка держит место. Строка появляется и уходит
// плавно: высота столбца меняется постепенно, и заголовок вместе с ней плавно отъезжает вверх или к центру (владелец,
// 2026-12-11: рывок заголовка не нравился)
@Composable
private fun Title(
    title: String,
    subtitle: TitleSubtitle?,
    modifier: Modifier = Modifier,
) {
    val duration = integerResource(android.R.integer.config_shortAnimTime)
    val lastSubtitle = remember { TitleSubtitleHolder() }
    if (subtitle != null) lastSubtitle.value = subtitle

    Column(modifier = modifier) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = TITLE_SIZE),
        )
        AnimatedVisibility(
            visible = subtitle != null,
            enter = fadeIn(tween(duration)) + expandVertically(tween(duration), expandFrom = Alignment.Top),
            exit = fadeOut(tween(duration)) + shrinkVertically(tween(duration), shrinkTowards = Alignment.Top),
            label = "subtitle visibility",
        ) {
            // Подзаголовок сменяется через затухание, как в CrossfadeSubtitleToolbar
            Crossfade(
                targetState = lastSubtitle.value,
                animationSpec = tween(durationMillis = duration),
                label = "subtitle",
            ) { subtitle ->
                if (subtitle != null) {
                    val color = MaterialTheme.colorScheme.onSurfaceVariant
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (subtitle.iconRes != null) {
                            Icon(
                                painter = painterResource(subtitle.iconRes),
                                contentDescription = null, // имя архива и так читается
                                modifier = Modifier
                                    .padding(end = SUBTITLE_ICON_PADDING_END)
                                    .size(SUBTITLE_ICON_SIZE),
                                tint = color,
                            )
                        }
                        Text(
                            text = subtitle.text,
                            color = color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = SUBTITLE_SIZE),
                        )
                    }
                }
            }
        }
    }
}

// Поле поиска вместо SearchView: подсказка, крестик очистки, Enter — поиск сразу
@Composable
private fun SearchField(
    initialQuery: String,
    requestFocus: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fieldState = rememberTextFieldState(initialQuery, TextRange(initialQuery.length))
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { // как SearchView при раскрытии; при возврате к результатам из прыжка — без клавиатуры
        if (requestFocus) focusRequester.requestFocus()
    }
    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }
            .drop(1) // начальный текст — не изменение
            .collect { currentOnQueryChange(it) }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MftlrsBareTextField(
            state = fieldState,
            hint = stringResource(androidx.appcompat.R.string.abc_search_hint),
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp)
                .focusRequester(focusRequester),
            imeAction = ImeAction.Search,
            onImeAction = { onSubmit(fieldState.text.toString()) },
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

// Создание в текущей папке — окно «+» (filelist/ui/page/CreatePage). Обычно — «+», выбор «Файл», «Папка». При выборе
// папки и сохранении файла для другого приложения — сразу «Новая папка»: новая папка бывает нужна, пустой файл — нет
// (имя сохраняемого вводится внизу). При выборе файлов и цели ссылки — ничего: новый пустой файл или папку другому
// приложению не отдать, а новый пустой файл как цель ссылки не нужен
@Composable
private fun CreateButton(
    pickOptions: PickOptions?,
    onCreate: (directoryOnly: Boolean) -> Unit,
) {
    when (pickOptions?.mode) {
        null ->
            BarIcon(
                iconRes = R.drawable.add_icon_white_24dp,
                descriptionRes = R.string.file_list_action_create,
                onClick = { onCreate(false) },
            )
        PickOptions.Mode.OPEN_DIRECTORY, PickOptions.Mode.CREATE_FILE ->
            BarIcon(
                iconRes = R.drawable.create_new_folder_icon_control_normal_24dp,
                descriptionRes = R.string.file_create_directory_title,
                onClick = { onCreate(true) },
            )
        PickOptions.Mode.OPEN_FILE, PickOptions.Mode.OPEN_ANY -> {}
    }
}

// Меню ⋮: только на обычном экране — вне режима выбора, поиска и выбора для другого приложения. Без «Вверх» (то
// же, что «Назад»), «Поделиться» папкой (её — из меню папки), «Показывать скрытые» (он в «Вид и сортировка») и
// «Выбрать все» (он в островке, который виден с входа в режим выбора), «Создать ярлык» (редкое; есть в меню папки)
@Composable
private fun OverflowMenu(
    state: FileListUiState.TopBar,
    onAction: (FileListTopBarAction) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }
    // Проверка при каждом открытии меню: Termux могли поставить, удалить или настроить, пока mftlrs открыт
    var isTermuxReady by remember { mutableStateOf(false) }

    fun select(action: FileListTopBarAction) {
        isExpanded = false
        onAction(action)
    }

    Box {
        // Описание — как у ⋮ AppCompat
        BarIcon(
            iconRes = R.drawable.more_vertical_icon_white_24dp,
            descriptionRes = androidx.appcompat.R.string.abc_action_menu_overflow_description,
            onClick = {
                isTermuxReady = Termux.isReady
                isExpanded = true
            },
        )
        MftlrsDropdownMenu(
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false },
        ) {
            MftlrsMenuItem(
                R.string.file_list_action_new_task,
                R.drawable.open_in_new_icon_control_normal_24dp,
                onClick = { select(FileListTopBarAction.NEW_TASK) },
            )
            MftlrsMenuItem(
                R.string.file_list_action_navigate_to,
                R.drawable.drive_file_move_icon_control_normal_24dp,
                onClick = { select(FileListTopBarAction.NAVIGATE_TO) },
            )
            MftlrsMenuItem(
                R.string.refresh,
                R.drawable.refresh_icon_control_normal_24dp,
                onClick = { select(FileListTopBarAction.REFRESH) },
            )
            // Не content_copy: его не спутать с «Копировать» файлов в островке и буфере
            MftlrsMenuItem(
                R.string.file_list_action_copy_path,
                R.drawable.link_icon_control_normal_24dp,
                onClick = { select(FileListTopBarAction.COPY_PATH) },
            )
            // Архив, сеть, SAF Termux не откроет; папки только для root — откроет с ошибкой, её покажет Termux
            if (state.isLinuxPath && isTermuxReady) {
                MftlrsMenuItem(
                    R.string.file_list_action_open_in_termux,
                    R.drawable.terminal_icon_control_normal_24dp,
                    onClick = { select(FileListTopBarAction.OPEN_IN_TERMUX) },
                )
            }
            if (state.isArchiveNameEncodingUnknown) {
                MftlrsMenuItem(
                    R.string.archive_name_encoding_action,
                    R.drawable.translate_icon_control_normal_24dp,
                    onClick = { select(FileListTopBarAction.ARCHIVE_NAME_ENCODING) },
                )
            }
            MftlrsMenuItem(
                R.string.file_list_action_add_bookmark,
                R.drawable.bookmark_add_icon_control_normal_24dp,
                onClick = { select(FileListTopBarAction.ADD_BOOKMARK) },
            )
        }
    }
}

// Иконка панели: цвет — ?colorControlNormal темы панели (textColorPrimary, то есть onSurface); недоступная —
// с прозрачностью 0,38, как неактивный пункт меню. Нужна и нижней панели
@Composable
internal fun BarIcon(
    @DrawableRes iconRes: Int,
    @StringRes descriptionRes: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurface

    MftlrsIconButton(
        onClick = onClick,
        label = stringResource(descriptionRes),
        enabled = enabled,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (enabled) color else color.copy(alpha = MFTLRS_DISABLED_ALPHA),
        )
    }
}
