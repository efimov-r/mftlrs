/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import android.text.TextUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.AppIconPackageName
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.appDirectoryPackageName
import me.zhanghai.android.files.file.contentPath
import me.zhanghai.android.files.file.fileSize
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.resolveSymbolicLinkTarget
import me.zhanghai.android.files.file.supportsThumbnail
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.fileItemMenuLayout
import me.zhanghai.android.files.provider.common.isEncrypted
import me.zhanghai.android.files.ui.compose.MftlrsContextMenuSource
import me.zhanghai.android.files.ui.compose.MftlrsContextMenuSourceKind
import me.zhanghai.android.files.ui.compose.mftlrsContextMenuSource
import me.zhanghai.android.files.ui.compose.rememberMftlrsContextMenuSource
import me.zhanghai.android.files.ui.theme.MftlrsTheme

// Элементы списка и сетки главного экрана — перенос удалённых file_item_list.xml, file_item_grid.xml и
// FileListAdapter; ripple, выделение и приглушение упрощены по сравнению с ними. Тап — открыть, в режиме
// выбора — отметить; долгое нажатие пальцем — элемент поднимается, меню у него, в широком окне — у места нажатия
// (MftlrsContextMenuHost); мышью — меню у курсора. В режиме выбора меню нет, долгое нажатие ничего не делает

private const val DISABLED_ALPHA = 0.38f // android:disabledAlpha темы Material 3
private const val CHECKED_ALPHA = 0.12f // CheckableItemBackground: colorPrimary с alpha 0,12
private const val GRID_THUMBNAIL_ASPECT_RATIO = 1.78f
private const val OUTLINE_ALPHA = 0.12f // material_on_surface_stroke

private val MENU_ROW_PADDING = 4.dp
private val MENU_ROW_BUTTON_MIN_WIDTH = 64.dp
private val MENU_ROW_LABEL_MIN_SIZE = 8.sp

@Composable
internal fun FileListItem(
    file: FileItem,
    isChecked: Boolean,
    isSelectionMode: Boolean,
    pickOptions: PickOptions?,
    nameEllipsize: TextUtils.TruncateAt,
    listener: FileItemListener,
    modifier: Modifier = Modifier,
) {
    val ui = rememberFileItemUi(file)
    val actions = rememberFileItemActions(file, isChecked, isSelectionMode, pickOptions, listener)

    FileListItemContent(
        ui = ui,
        isChecked = isChecked,
        isSelectionMode = isSelectionMode,
        isSelectable = actions.isSelectable,
        isEnabled = actions.isEnabled,
        nameEllipsize = nameEllipsize,
        onClick = actions.onClick,
        menu = actions.menu,
        modifier = modifier,
    )
}

@Composable
internal fun FileGridItem(
    file: FileItem,
    isChecked: Boolean,
    isSelectionMode: Boolean,
    pickOptions: PickOptions?,
    listener: FileItemListener,
    modifier: Modifier = Modifier,
) {
    val ui = rememberFileItemUi(file)
    val actions = rememberFileItemActions(file, isChecked, isSelectionMode, pickOptions, listener)

    FileGridItemContent(
        ui = ui,
        isChecked = isChecked,
        isSelectionMode = isSelectionMode,
        isSelectable = actions.isSelectable,
        isEnabled = actions.isEnabled,
        onClick = actions.onClick,
        menu = actions.menu,
        modifier = modifier,
    )
}

// Можно ли выбрать файл в режиме выбора (из удалённого FileListAdapter)
internal fun isFileSelectable(file: FileItem, pickOptions: PickOptions?): Boolean {
    pickOptions ?: return true
    return when (pickOptions.mode) {
        PickOptions.Mode.OPEN_FILE ->
            !file.attributes.isDirectory && !file.isBrokenSymbolicLink // битую не открыть
                && pickOptions.mimeTypes.any { it.match(file.mimeType) }
        PickOptions.Mode.CREATE_FILE ->
            !file.attributes.isDirectory && pickOptions.mimeTypes.any { it.match(file.mimeType) }
        PickOptions.Mode.OPEN_DIRECTORY -> file.attributes.isDirectory
        PickOptions.Mode.OPEN_ANY -> pickOptions.isStorageAllowed(file.path) // битая — тоже цель
    }
}

// Переключить выделение; при !allowMultiple сначала снять прежнее (из удалённого FileListAdapter)
private fun selectFile(
    file: FileItem,
    isChecked: Boolean,
    pickOptions: PickOptions?,
    listener: FileItemListener,
) {
    if (!isFileSelectable(file, pickOptions)) return
    if (!isChecked && pickOptions != null && !pickOptions.allowMultiple) {
        listener.clearSelectedFiles()
    }
    listener.selectFile(file, !isChecked)
}

// Что показать; без Path и атрибутов, чтобы превью строились без файловой системы
private data class FileItemUi(
    val name: String,
    val description: String?, // у папки нет, у ссылки — цель
    val isDescriptionLink: Boolean = false, // цель ссылки: обрезка посередине
    val isDescriptionError: Boolean = false, // битая ссылка: красным
    val isDirectory: Boolean,
    @DrawableRes val iconRes: Int,
    val thumbnail: Any?, // модель Coil: Pair<Path, BasicFileAttributes>
    val isApk: Boolean, // в сетке миниатюра APK — значок приложения по центру, не на всё превью
    val appIconPackageName: AppIconPackageName?,
    @DrawableRes val badgeRes: Int?,
)

// Пункты контекстного меню элемента; какие видны и какие в ряду кнопок — fileItemMenuLayout. DELETE — красным
internal enum class FileItemMenuAction(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int? = null, // у кнопок ряда; пункты списка — без иконок
    val isDestructive: Boolean = false,
) {
    SELECT(R.string.select),
    OPEN_WITH(R.string.file_item_action_open_with),
    SHARE(R.string.share, R.drawable.share_icon_control_normal_24dp),
    CUT(R.string.cut, R.drawable.cut_icon_control_normal_24dp),
    COPY(R.string.copy, R.drawable.copy_icon_control_normal_24dp),
    CREATE_LINK(R.string.file_item_action_create_symbolic_link),
    RENAME(R.string.rename, R.drawable.edit_icon_control_normal_24dp), // edit_icon полупрозрачная: Icon оставляет альфу
    ARCHIVE(R.string.file_item_action_archive),
    EXTRACT(R.string.file_item_action_extract),
    COPY_PATH(R.string.file_item_action_copy_path),
    ADD_BOOKMARK(R.string.file_item_action_add_bookmark),
    CREATE_SHORTCUT(R.string.file_item_action_create_shortcut),
    PROPERTIES(R.string.file_item_action_properties),
    DELETE(R.string.delete, isDestructive = true),
}

private class FileItemMenuItem(
    val action: FileItemMenuAction,
    val onClick: () -> Unit,
)

// Первая строка меню у ссылки — полный путь цели, над пунктами
private class FileItemMenuHeader(
    val targetPath: String,
    val isBroken: Boolean, // красным «Цель не найдена», не нажимается
    val onClick: (() -> Unit)?,
)

// Меню элемента: у ссылки сверху её цель, под ней ряд кнопок, ниже группы пунктов
private class FileItemMenu(
    val header: FileItemMenuHeader?,
    val row: List<FileItemMenuItem>,
    val groups: List<List<FileItemMenuItem>>,
) {
    val isEmpty: Boolean get() = row.isEmpty() && groups.isEmpty() // режим выбора: меню не открывается
}

private class FileItemActions(
    val isSelectable: Boolean, // в режиме выбора — с флажком; иначе (папка при выборе файлов) тап — переход
    val isEnabled: Boolean,
    val onClick: () -> Unit,
    val menu: FileItemMenu,
)

@Composable
private fun rememberFileItemUi(file: FileItem): FileItemUi {
    val context = LocalContext.current
    val separator = stringResource(R.string.file_item_description_separator) // не через context: lint, смена конфигурации
    val linkFormat = stringResource(R.string.file_item_description_symbolic_link_format)
    val brokenLinkFormat = stringResource(R.string.file_item_description_broken_symbolic_link_format)
    return remember(file, separator, linkFormat, brokenLinkFormat) {
        val attributes = file.attributes
        val isDirectory = attributes.isDirectory
        val linkTarget = file.symbolicLinkTarget
        val isBrokenLink = file.isBrokenSymbolicLink
        val description = when {
            linkTarget != null -> (if (isBrokenLink) brokenLinkFormat else linkFormat).format(linkTarget)
            isDirectory -> null
            else -> {
                val lastModificationTime = attributes.lastModifiedTime().toInstant().formatShort(context)
                val size = attributes.fileSize.formatHumanReadable(context)
                listOf(lastModificationTime, size).joinToString(separator)
            }
        }
        val badgeRes = if (file.attributesNoFollowLinks.isSymbolicLink) {
            if (file.isSymbolicLinkBroken) {
                R.drawable.error_badge_icon_18dp
            } else {
                R.drawable.symbolic_link_badge_icon_18dp
            }
        } else if (file.attributesNoFollowLinks.isEncrypted()) {
            R.drawable.encrypted_badge_icon_18dp
        } else {
            null
        }

        FileItemUi(
            name = file.name,
            description = description,
            isDescriptionLink = linkTarget != null,
            isDescriptionError = isBrokenLink,
            isDirectory = isDirectory,
            iconRes = file.mimeType.iconRes,
            thumbnail = if (file.supportsThumbnail) file.contentPath to attributes else null, // у ссылки — цель: Coil определяет тип по имени
            isApk = file.mimeType.isApk,
            appIconPackageName = file.appDirectoryPackageName?.let { AppIconPackageName(it) },
            badgeRes = badgeRes,
        )
    }
}

@Composable
private fun rememberFileItemActions(
    file: FileItem,
    isChecked: Boolean,
    isSelectionMode: Boolean,
    pickOptions: PickOptions?,
    listener: FileItemListener,
): FileItemActions = remember(file, isChecked, isSelectionMode, pickOptions, listener) {
    val select = { selectFile(file, isChecked, pickOptions, listener) }
    val open = { listener.openFile(file) }
    val isSelectable = isFileSelectable(file, pickOptions)
    val menuLayout = fileItemMenuLayout(file, isSelectionMode, pickOptions)
    val menuItem = { action: FileItemMenuAction ->
        FileItemMenuItem(action) { onFileItemMenuAction(action, file, listener, select) }
    }

    FileItemActions(
        isSelectable = isSelectable,
        isEnabled = isSelectable || file.attributes.isDirectory,
        // Папка при выборе файлов для другого приложения не выбирается — тап по ней и в режиме выбора ведёт в неё
        onClick = if (isSelectionMode && isSelectable) select else open,
        // Меню — этого элемента; в режиме выбора его нет: действия над всеми отмеченными — в островке
        menu = FileItemMenu(
            header = symbolicLinkMenuHeader(file, listener),
            row = menuLayout.row.map(menuItem),
            groups = menuLayout.groups.map { group -> group.map(menuItem) },
        ),
    )
}

private fun symbolicLinkMenuHeader(file: FileItem, listener: FileItemListener): FileItemMenuHeader? {
    val target = file.symbolicLinkTarget ?: return null
    val targetPath = file.path.resolveSymbolicLinkTarget(target).toUserFriendlyString()
    if (file.isBrokenSymbolicLink) return FileItemMenuHeader(targetPath, true, null)
    return FileItemMenuHeader(targetPath, false) { listener.navigateToSymbolicLinkTarget(file) }
}

private fun onFileItemMenuAction(
    action: FileItemMenuAction,
    file: FileItem,
    listener: FileItemListener,
    select: () -> Unit,
) {
    when (action) {
        FileItemMenuAction.SELECT -> select()
        FileItemMenuAction.OPEN_WITH -> listener.openFileWith(file)
        FileItemMenuAction.SHARE -> listener.shareFile(file)
        FileItemMenuAction.CUT -> listener.cutFile(file)
        FileItemMenuAction.COPY -> listener.copyFile(file)
        FileItemMenuAction.CREATE_LINK -> listener.createSymbolicLinkTo(file)
        FileItemMenuAction.RENAME -> listener.showRenameFileDialog(file)
        FileItemMenuAction.ARCHIVE -> listener.showCreateArchiveDialog(file)
        FileItemMenuAction.EXTRACT -> listener.extractFile(file)
        FileItemMenuAction.COPY_PATH -> listener.copyPath(file)
        FileItemMenuAction.ADD_BOOKMARK -> listener.addBookmark(file)
        FileItemMenuAction.CREATE_SHORTCUT -> listener.createShortcut(file)
        FileItemMenuAction.PROPERTIES -> listener.showPropertiesDialog(file)
        FileItemMenuAction.DELETE -> listener.confirmDeleteFile(file)
    }
}

// Строка списка; в режиме выбора слева флажок, строка сдвигается вправо. У того, что выбрать нельзя, флажок
// прозрачный: строки остаются на одной линии
@Composable
private fun FileListItemContent(
    ui: FileItemUi,
    isChecked: Boolean,
    isSelectionMode: Boolean,
    isEnabled: Boolean,
    nameEllipsize: TextUtils.TruncateAt,
    onClick: () -> Unit,
    menu: FileItemMenu,
    modifier: Modifier = Modifier,
    isSelectable: Boolean = true,
) {
    var isThumbnailLoaded by remember(ui.thumbnail) { mutableStateOf(false) }

    FileItemContainer(
        isChecked = isChecked,
        isSelectionMode = isSelectionMode && isSelectable,
        isEnabled = isEnabled,
        onClick = onClick,
        menu = menu,
        kind = MftlrsContextMenuSourceKind.ROW,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(dimensionResource(R.dimen.two_line_list_item_height)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(visible = isSelectionMode) { // появляется с расширением: строка уезжает вправо
                Checkbox(
                    checked = isChecked,
                    onCheckedChange = null, // переключает тап по всему элементу
                    modifier = Modifier
                        .padding(start = dimensionResource(R.dimen.screen_edge_margin))
                        .alpha(if (isSelectable) 1f else 0f),
                )
            }

            FileItemIcon(
                ui = ui,
                modifier = Modifier.padding(
                    start = dimensionResource(R.dimen.screen_edge_margin_minus_4dp),
                    end = dimensionResource(R.dimen.content_start_from_screen_edge_margin_minus_44dp),
                ),
                isIconVisible = !isThumbnailLoaded, // миниатюра загрузилась — значок типа скрыт
            ) {
                if (ui.thumbnail != null) {
                    AsyncImage(
                        model = ui.thumbnail,
                        contentDescription = null,
                        imageLoader = LocalContext.current.imageLoader,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                        onSuccess = { isThumbnailLoaded = true },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = dimensionResource(R.dimen.screen_edge_margin)),
            ) {
                FileItemName(
                    name = ui.name,
                    ellipsize = nameEllipsize,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (ui.description != null) {
                    Text(
                        text = ui.description,
                        color = if (ui.isDescriptionError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = if (ui.isDescriptionLink) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis, // у пути важен конец — имя цели
                        softWrap = false, // как у имени: обрезка в одной строке
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

// Плитка сетки; в режиме выбора флажок в левом верхнем углу превью — у того, что можно выбрать
@Composable
private fun FileGridItemContent(
    ui: FileItemUi,
    isChecked: Boolean,
    isSelectionMode: Boolean,
    isEnabled: Boolean,
    onClick: () -> Unit,
    menu: FileItemMenu,
    modifier: Modifier = Modifier,
    isSelectable: Boolean = true,
) {
    FileItemContainer(
        isChecked = isChecked,
        isSelectionMode = isSelectionMode && isSelectable,
        isEnabled = isEnabled,
        onClick = onClick,
        menu = menu,
        kind = MftlrsContextMenuSourceKind.TILE,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val screenEdgeMargin = dimensionResource(R.dimen.screen_edge_margin)
            Box(
                modifier = Modifier
                    .padding(start = screenEdgeMargin, top = screenEdgeMargin, end = screenEdgeMargin)
                    .fillMaxWidth()
                    .aspectRatio(GRID_THUMBNAIL_ASPECT_RATIO),
            ) {
                FileGridThumbnail(
                    ui = ui,
                    modifier = Modifier.matchParentSize(),
                )
                FileGridCheckbox(
                    isVisible = isSelectionMode && isSelectable,
                    isChecked = isChecked,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                )
            }

            Row(
                modifier = Modifier
                    .padding(bottom = dimensionResource(R.dimen.screen_edge_margin_minus_8dp))
                    .fillMaxWidth()
                    .height(dimensionResource(R.dimen.single_line_list_item_height)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val edgeMargin = dimensionResource(R.dimen.screen_edge_margin_minus_12dp)
                FileItemIcon(
                    ui = ui,
                    modifier = Modifier.padding(start = edgeMargin),
                )

                Text(
                    text = ui.name,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )

                Spacer( // как иконка слева: имя по центру под превью
                    modifier = Modifier
                        .padding(end = edgeMargin)
                        .size(dimensionResource(R.dimen.touch_target_size)),
                )
            }
        }
    }
}

// Флажок в углу превью, на подложке: виден и поверх картинки. Отдельно: внутри Column взялся бы
// ColumnScope.AnimatedVisibility
@Composable
private fun FileGridCheckbox(
    isVisible: Boolean,
    isChecked: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = isVisible,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Checkbox(
            checked = isChecked,
            onCheckedChange = null, // переключает тап по всему элементу
            modifier = Modifier.background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp)),
        )
    }
}

// Элемент целиком: тап; долгое нажатие пальцем — элемент поднимается над затемнённым экраном, меню у него, в широком
// окне — у места нажатия (MftlrsContextMenuHost); правая кнопка и долгое нажатие мышью (и долгое нажатие без слоя —
// превью) — меню в месте нажатия, без подъёма и вибрации; фон выделения; недоступный приглушён целиком. В режиме выбора
// для TalkBack — отмечен или нет. testTag — id элемента в дереве accessibility (mobile-mcp)
@Composable
private fun FileItemContainer(
    isChecked: Boolean,
    isSelectionMode: Boolean,
    isEnabled: Boolean,
    onClick: () -> Unit,
    menu: FileItemMenu,
    kind: MftlrsContextMenuSourceKind,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var pressPosition by remember { mutableStateOf(Offset.Zero) }
    var menuOffset by remember { mutableStateOf(IntOffset.Zero) }
    var isMenuExpanded by remember { mutableStateOf(false) }
    // Пункты на момент открытия: после «Выбрать» меню пропадает (режим выбора), и закрывающееся меню прыгало бы
    var shownMenu by remember { mutableStateOf<FileItemMenu?>(null) }
    val currentMenu by rememberUpdatedState(menu)
    val interactionSource = remember { MutableInteractionSource() }
    val contextMenu = rememberMftlrsContextMenuSource(interactionSource, isEnabled && !menu.isEmpty)
    val openMenu = remember {
        {
            if (!currentMenu.isEmpty) {
                shownMenu = currentMenu
                menuOffset = pressPosition.round()
                isMenuExpanded = true
            }
        }
    }
    // Меню нет (режим выбора) — долгое нажатие ничего не делает: onLongClick остаётся, чтобы не сработал тап
    val liftMenu = remember(contextMenu, kind) {
        {
            val openedMenu = currentMenu
            if (!openedMenu.isEmpty) {
                val isLifted = contextMenu.open(pressPosition, kind) { close ->
                    FileItemMenuContent(openedMenu, close)
                }
                if (!isLifted) openMenu()
            }
        }
    }
    val checkedColor = MaterialTheme.colorScheme.primary.copy(alpha = CHECKED_ALPHA)

    Box(
        modifier = modifier
            .testTag("fileItem")
            .alpha(if (isEnabled) 1f else DISABLED_ALPHA)
            .mftlrsContextMenuSource(contextMenu)
            .background(if (isChecked) checkedColor else Color.Transparent)
            .semantics {
                if (isSelectionMode) {
                    toggleableState = ToggleableState(isChecked)
                }
            }
            .contextMenuPointer(
                isEnabled = isEnabled,
                contextMenu = contextMenu,
                onPress = { pressPosition = it },
                onSecondaryClick = openMenu,
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = isEnabled,
                hapticFeedbackEnabled = false, // вибрация — при подъёме элемента (MftlrsContextMenuSource.open)
                onLongClick = liftMenu,
                onClick = onClick,
            ),
    ) {
        content()

        Box(modifier = Modifier.offset { menuOffset }) { // точка нажатия — якорь меню
            DropdownMenu(
                expanded = isMenuExpanded,
                onDismissRequest = { isMenuExpanded = false },
            ) {
                shownMenu?.let { FileItemMenuContent(it) { isMenuExpanded = false } }
            }
        }
    }
}

// Содержимое контекстного меню: у ссылки сверху её цель, под ней ряд кнопок, ниже пункты группами, между ними
// разделитель. Пункт и кнопка сначала закрывают меню (onDismiss), потом действуют
@Composable
private fun FileItemMenuContent(
    menu: FileItemMenu,
    onDismiss: () -> Unit,
) {
    menu.header?.let {
        val onHeaderClick = it.onClick
        DropdownMenuItem(
            text = { SymbolicLinkTargetText(it) },
            onClick = {
                onDismiss()
                onHeaderClick?.invoke()
            },
            enabled = onHeaderClick != null,
        )
        MenuGroupDivider()
    }
    if (menu.row.isNotEmpty()) {
        FileItemMenuRow(menu.row, onDismiss)
        if (menu.groups.isNotEmpty()) MenuGroupDivider()
    }
    menu.groups.forEachIndexed { index, group ->
        if (index > 0) MenuGroupDivider()
        group.forEach { item ->
            DropdownMenuItem(
                text = { Text(stringResource(item.action.titleRes)) },
                onClick = {
                    onDismiss()
                    item.onClick()
                },
                colors = if (item.action.isDestructive) {
                    MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error)
                } else {
                    MenuDefaults.itemColors()
                },
            )
        }
    }
}

@Composable
private fun MenuGroupDivider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
}

// Ряд кнопок над пунктами меню: иконка, под ней подпись. Кнопки одной ширины: Row с весами просит у меню ширину по
// самой длинной подписи, меню ограничивает её своей шириной — тогда длинная подпись мельче
@Composable
private fun FileItemMenuRow(
    items: List<FileItemMenuItem>,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MENU_ROW_PADDING),
    ) {
        items.forEach { item ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(min = MENU_ROW_BUTTON_MIN_WIDTH)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button) {
                        onDismiss()
                        item.onClick()
                    }
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item.action.iconRes?.let { iconRes ->
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null, // подпись рядом
                    )
                }
                MenuRowLabel(
                    text = stringResource(item.action.titleRes),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

// Подпись кнопки ряда в одну строку; не влезла — мельче, до MENU_ROW_LABEL_MIN_SIZE. Обычное начертание и без
// разрядки: «Переименовать» должно влезть в четверть меню
@Composable
private fun MenuRowLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.labelSmall.copy(
        color = LocalContentColor.current,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        textAlign = TextAlign.Center,
    )

    Layout(
        content = {
            BasicText( // только для замера, не показывается
                text = text,
                modifier = Modifier.clearAndSetSemantics {},
                style = style,
                maxLines = 1,
                softWrap = false,
            )
            BasicText(
                text = text,
                style = style,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = MENU_ROW_LABEL_MIN_SIZE, maxFontSize = style.fontSize),
            )
        },
        modifier = modifier,
        measurePolicy = MenuRowLabelMeasurePolicy,
    )
}

// Ширину для ряда (intrinsic) и высоту строки даёт подпись полного размера: что отвечает на такие запросы текст с
// autoSize, не проверено. На экране — подпись с autoSize, по центру
private object MenuRowLabelMeasurePolicy : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val (full, fitted) = measurables
        val placeable = fitted.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.constrainWidth(placeable.width)
        val height = constraints.constrainHeight(maxOf(placeable.height, full.maxIntrinsicHeight(Constraints.Infinity)))

        return layout(width, height) {
            placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables[0].minIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables[0].maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        measurables[0].minIntrinsicHeight(Constraints.Infinity)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        measurables[0].maxIntrinsicHeight(Constraints.Infinity)
}

// Запоминает место нажатия: там откроется меню. Правая кнопка мыши открывает меню, а до клика нажатие не доходит.
// Элемент поднят долгим нажатием, а палец ещё на нём — движения пальца забирает элемент: список не прокручивается
private fun Modifier.contextMenuPointer(
    isEnabled: Boolean,
    contextMenu: MftlrsContextMenuSource,
    onPress: (Offset) -> Unit,
    onSecondaryClick: () -> Unit,
): Modifier =
    pointerInput(isEnabled, contextMenu) {
        if (!isEnabled) return@pointerInput

        awaitEachGesture {
            val down = awaitPointerEvent(PointerEventPass.Initial)
            if (down.type != PointerEventType.Press) return@awaitEachGesture
            onPress(down.changes.first().position)
            val isSecondary = down.buttons.isSecondaryPressed
            if (isSecondary) down.changes.forEach { it.consume() }

            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (isSecondary || contextMenu.isLifted) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            if (isSecondary) onSecondaryClick()
        }
    }

// Превью 1,78 : 1 — значок папки, миниатюра с контуром или значок типа по центру
@Composable
private fun FileGridThumbnail(
    ui: FileItemUi,
    modifier: Modifier = Modifier,
) {
    var isThumbnailLoaded by remember(ui.thumbnail) { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp) // shapeAppearanceSmallComponent Material 3

    if (ui.isDirectory) {
        Image(
            painter = painterResource(R.drawable.file_directory_thumbnail),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
        return
    }

    Box(modifier = modifier) {
        val largeIconSize = dimensionResource(R.dimen.large_icon_size)
        val iconModifier = Modifier
            .align(Alignment.Center)
            .size(largeIconSize)
        if (ui.isApk && ui.thumbnail != null) {
            val iconPainter = painterResource(ui.iconRes)
            AsyncImage(
                model = ui.thumbnail,
                contentDescription = null,
                imageLoader = LocalContext.current.imageLoader,
                modifier = iconModifier,
                placeholder = iconPainter,
                error = iconPainter,
                contentScale = ContentScale.Crop,
            )
        } else {
            if (!isThumbnailLoaded) {
                Image(
                    painter = painterResource(ui.iconRes),
                    contentDescription = null,
                    modifier = iconModifier,
                    contentScale = ContentScale.Crop,
                )
            }
            if (ui.thumbnail != null) {
                AsyncImage(
                    model = ui.thumbnail,
                    contentDescription = null,
                    imageLoader = LocalContext.current.imageLoader,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape),
                    contentScale = ContentScale.Crop,
                    onSuccess = { isThumbnailLoaded = true },
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = OUTLINE_ALPHA),
                    shape = shape,
                )
        )
    }
}

// Иконка 48 dp: значок типа, миниатюра (extra), значок приложения, бейдж ссылки или шифрования
@Composable
private fun FileItemIcon(
    ui: FileItemUi,
    modifier: Modifier = Modifier,
    isIconVisible: Boolean = true,
    thumbnail: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier = modifier
            .size(dimensionResource(R.dimen.touch_target_size))
            .padding(dimensionResource(R.dimen.touch_target_large_icon_padding)),
    ) {
        if (isIconVisible) {
            Image(
                painter = painterResource(ui.iconRes),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(dimensionResource(R.dimen.icon_size)),
                contentScale = ContentScale.Crop,
            )
        }
        thumbnail()

        if (ui.appIconPackageName != null) {
            AsyncImage(
                model = ui.appIconPackageName,
                contentDescription = null,
                imageLoader = LocalContext.current.imageLoader,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 0.5.dp, y = 0.5.dp)
                    .size(dimensionResource(R.dimen.badge_size_plus_1dp)),
            )
        }
        if (ui.badgeRes != null) {
            Image(
                painter = painterResource(ui.badgeRes),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dimensionResource(R.dimen.badge_size))
                    .background(MaterialTheme.colorScheme.surface, CircleShape), // badge_background_18dp
            )
        }
    }
}

// Строка цели в меню ссылки: мелко, длинный путь обрезан посередине — видно начало и имя цели; у битой — красным.
// Цвет задан явно: у неактивного пункта меню (битая) иначе был бы бледный
@Composable
private fun SymbolicLinkTargetText(header: FileItemMenuHeader) {
    val formatRes = if (header.isBroken) {
        R.string.file_item_description_broken_symbolic_link_format
    } else {
        R.string.file_item_description_symbolic_link_format
    }
    Text(
        text = stringResource(formatRes, header.targetPath),
        color = if (header.isBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        overflow = TextOverflow.MiddleEllipsis,
        softWrap = false,
        maxLines = 1,
        style = MaterialTheme.typography.bodySmall,
    )
}

// Имя в одну строку с обрезкой по настройке FILE_NAME_ELLIPSIZE; MARQUEE — бегущая строка
@Composable
private fun FileItemName(
    name: String,
    ellipsize: TextUtils.TruncateAt,
    style: TextStyle,
) {
    val isMarquee = ellipsize == TextUtils.TruncateAt.MARQUEE
    val overflow = when (ellipsize) {
        TextUtils.TruncateAt.START -> TextOverflow.StartEllipsis
        TextUtils.TruncateAt.MIDDLE -> TextOverflow.MiddleEllipsis
        TextUtils.TruncateAt.END -> TextOverflow.Ellipsis
        else -> TextOverflow.Clip
    }

    Text(
        text = name,
        modifier = if (isMarquee) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier,
        overflow = overflow,
        softWrap = false,
        maxLines = 1,
        style = style,
    )
}

private val previewFile = FileItemUi(
    name = "Отчёт за ноябрь с длинным названием файла.pdf",
    description = "18 нояб. · 2,4 МБ",
    isDirectory = false,
    iconRes = R.drawable.file_pdf_icon,
    thumbnail = null,
    isApk = false,
    appIconPackageName = null,
    badgeRes = null,
)

private val previewDirectory = FileItemUi(
    name = "Download",
    description = "→ /storage/emulated/0/Download",
    isDescriptionLink = true,
    isDirectory = true,
    iconRes = R.drawable.file_directory_icon,
    thumbnail = null,
    isApk = false,
    appIconPackageName = null,
    badgeRes = R.drawable.symbolic_link_badge_icon_18dp,
)

private val previewMenu = FileItemMenu(
    header = null,
    row = listOf(
        FileItemMenuAction.CUT,
        FileItemMenuAction.COPY,
        FileItemMenuAction.RENAME,
        FileItemMenuAction.SHARE,
    ).map { FileItemMenuItem(it) {} },
    groups = listOf(
        listOf(FileItemMenuItem(FileItemMenuAction.SELECT) {}),
        listOf(FileItemMenuItem(FileItemMenuAction.OPEN_WITH) {}),
        listOf(FileItemMenuItem(FileItemMenuAction.ARCHIVE) {}),
        listOf(FileItemMenuItem(FileItemMenuAction.PROPERTIES) {}),
        listOf(FileItemMenuItem(FileItemMenuAction.DELETE) {}),
    ),
)

@Composable
private fun PreviewListItems() {
    Surface {
        Column {
            FileListItemContent(
                ui = previewDirectory,
                isChecked = false,
                isSelectionMode = false,
                isEnabled = true,
                nameEllipsize = TextUtils.TruncateAt.END,
                onClick = {},
                menu = previewMenu,
            )
            FileListItemContent(
                ui = previewFile,
                isChecked = false,
                isSelectionMode = false,
                isEnabled = false,
                nameEllipsize = TextUtils.TruncateAt.END,
                onClick = {},
                menu = previewMenu,
            )
            FileListItemContent(
                ui = previewDirectory,
                isChecked = false,
                isSelectionMode = true,
                isEnabled = true,
                nameEllipsize = TextUtils.TruncateAt.END,
                onClick = {},
                menu = previewMenu,
            )
            FileListItemContent(
                ui = previewFile,
                isChecked = true,
                isSelectionMode = true,
                isEnabled = true,
                nameEllipsize = TextUtils.TruncateAt.MIDDLE,
                onClick = {},
                menu = previewMenu,
            )
        }
    }
}

@Composable
private fun PreviewGridItems() {
    Surface {
        Column {
            Row {
                FileGridItemContent(
                    ui = previewDirectory,
                    isChecked = false,
                    isSelectionMode = false,
                    isEnabled = true,
                    onClick = {},
                    menu = previewMenu,
                    modifier = Modifier.width(180.dp),
                )
                FileGridItemContent(
                    ui = previewFile,
                    isChecked = false,
                    isSelectionMode = false,
                    isEnabled = true,
                    onClick = {},
                    menu = previewMenu,
                    modifier = Modifier.width(180.dp),
                )
            }
            Row {
                FileGridItemContent(
                    ui = previewDirectory,
                    isChecked = false,
                    isSelectionMode = true,
                    isEnabled = true,
                    onClick = {},
                    menu = previewMenu,
                    modifier = Modifier.width(180.dp),
                )
                FileGridItemContent(
                    ui = previewFile,
                    isChecked = true,
                    isSelectionMode = true,
                    isEnabled = true,
                    onClick = {},
                    menu = previewMenu,
                    modifier = Modifier.width(180.dp),
                )
            }
        }
    }
}

@Preview(name = "Список, светлая")
@Composable
private fun FileListItemLightPreview() {
    MftlrsTheme(darkTheme = false) { PreviewListItems() }
}

@Preview(name = "Список, тёмная")
@Composable
private fun FileListItemDarkPreview() {
    MftlrsTheme(darkTheme = true) { PreviewListItems() }
}

@Preview(name = "Сетка, светлая")
@Composable
private fun FileGridItemLightPreview() {
    MftlrsTheme(darkTheme = false) { PreviewGridItems() }
}

@Preview(name = "Сетка, тёмная")
@Composable
private fun FileGridItemDarkPreview() {
    MftlrsTheme(darkTheme = true) { PreviewGridItems() }
}

// Меню файла, как в MftlrsContextMenuHost: ширина по содержимому, 112–344 dp
@Preview(name = "Меню файла", locale = "ru")
@Composable
private fun FileItemMenuPreview() {
    MftlrsTheme(darkTheme = false) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MenuDefaults.containerColor,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 112.dp, max = 344.dp)
                    .width(IntrinsicSize.Max)
                    .padding(vertical = 8.dp),
            ) {
                FileItemMenuContent(previewMenu) {}
            }
        }
    }
}
