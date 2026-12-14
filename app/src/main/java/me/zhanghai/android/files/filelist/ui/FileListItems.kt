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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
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
import me.zhanghai.android.files.file.SymbolicLinkTargetProblem
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.isSymbolicLinkTargetUnreadable
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.supportsThumbnail
import me.zhanghai.android.files.file.symbolicLinkTargetDisplayPath
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.fileItemMenuLayout
import me.zhanghai.android.files.provider.common.isEncrypted
import me.zhanghai.android.files.ui.compose.MFTLRS_MENU_SHAPE
import me.zhanghai.android.files.ui.compose.MFTLRS_MENU_WIDTH
import me.zhanghai.android.files.ui.compose.MftlrsContextMenuSource
import me.zhanghai.android.files.ui.compose.MftlrsDropdownMenu
import me.zhanghai.android.files.ui.compose.MftlrsDropdownMenuItem
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsMenuItem
import me.zhanghai.android.files.ui.compose.MftlrsContextMenuSourceKind
import me.zhanghai.android.files.ui.compose.mftlrsContextMenuSource
import me.zhanghai.android.files.ui.compose.rememberMftlrsContextMenuSource
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA
import me.zhanghai.android.files.ui.theme.MftlrsTheme

// Элементы списка и сетки главного экрана — перенос удалённых file_item_list.xml, file_item_grid.xml и
// FileListAdapter; выделение и приглушение упрощены по сравнению с ними, вместо волны — подсветка. Тап — открыть, в режиме
// выбора — отметить; долгое нажатие пальцем — элемент поднимается, меню у него, в широком окне — у места нажатия
// (MftlrsContextMenuHost); мышью — меню у курсора. В режиме выбора меню нет, долгое нажатие ничего не делает

private const val CHECKED_ALPHA = 0.12f // CheckableItemBackground: colorPrimary с alpha 0,12
private const val GRID_THUMBNAIL_ASPECT_RATIO = 1.78f

private const val MENU_ROW_SLOT_COUNT = 4
private val MENU_ROW_PADDING = 4.dp

// Значки элементов — один Painter на значок и место на весь экран (ставит FileListRoot): векторный значок рисуется в
// картинку один раз, а не в каждой новой строке — у VectorPainter картинка своя. Место — свой размер: один Painter
// разного размера перерисовывал бы картинку на каждом кадре
internal class FileIconPainters {
    private val painters = mutableMapOf<Pair<Int, FileIconPlace>, Painter>()

    @Composable
    fun get(@DrawableRes id: Int, place: FileIconPlace): Painter {
        val key = id to place
        return painters[key] ?: painterResource(id).also { painters[key] = it }
    }
}

internal enum class FileIconPlace { ICON, LARGE_ICON, THUMBNAIL, BADGE }

internal val LocalFileIconPainters = staticCompositionLocalOf<FileIconPainters?> { null } // нет — как обычно (превью)

@Composable
private fun fileIconPainter(@DrawableRes id: Int, place: FileIconPlace): Painter =
    LocalFileIconPainters.current?.get(id, place) ?: painterResource(id)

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
    val ui = rememberFileItemUi(file, isDescriptionShown = false) // в плитке только имя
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
            !file.attributes.isDirectory && !file.isSymbolicLinkTargetUnreadable // битую и без доступа не открыть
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

// Пункты контекстного меню элемента; какие видны и какие в ряду кнопок — fileItemMenuLayout. Значок — один на действие
// во всём приложении: те же, что у кнопки режима выбора, в ⋮ сверху и в островке выделения. DELETE — красным
internal enum class FileItemMenuAction(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    val isDestructive: Boolean = false,
) {
    SELECT(R.string.select, R.drawable.check_box_icon_control_normal_24dp),
    OPEN_WITH(R.string.file_item_action_open_with, R.drawable.apps_icon_control_normal_24dp), // выбор приложения
    SHARE(R.string.share, R.drawable.share_icon_control_normal_24dp),
    CUT(R.string.cut, R.drawable.cut_icon_control_normal_24dp),
    COPY(R.string.copy, R.drawable.copy_icon_control_normal_24dp),
    CREATE_LINK(R.string.file_item_action_create_symbolic_link, R.drawable.add_link_icon_control_normal_24dp),
    RENAME(R.string.rename, R.drawable.edit_icon_control_normal_24dp), // edit_icon полупрозрачная: Icon оставляет альфу
    ARCHIVE(R.string.file_item_action_archive, R.drawable.archive_icon_control_normal_24dp),
    EXTRACT(R.string.file_item_action_extract, R.drawable.extract_icon_control_normal_24dp),
    COPY_PATH(R.string.file_item_action_copy_path, R.drawable.link_icon_control_normal_24dp), // как в ⋮: не content_copy
    ADD_BOOKMARK(R.string.file_item_action_add_bookmark, R.drawable.bookmark_add_icon_control_normal_24dp),
    CREATE_SHORTCUT(R.string.file_item_action_create_shortcut, R.drawable.add_to_home_screen_icon_control_normal_24dp),
    PROPERTIES(R.string.file_item_action_properties, R.drawable.information_icon_white_24dp),
    DELETE(R.string.delete, R.drawable.delete_icon_control_normal_24dp, isDestructive = true),
}

private class FileItemMenuItem(
    val action: FileItemMenuAction,
    val onClick: () -> Unit,
)

// Первая строка меню у ссылки — полный путь цели, над пунктами
private class FileItemMenuHeader(
    val targetPath: String,
    @StringRes val formatRes: Int, // «→ цель» или причина: «Цель не найдена → цель»
    val isBroken: Boolean, // красным, не нажимается
    val onClick: (() -> Unit)?,
)

// Строка цели ссылки: «→ цель» или почему цель не прочитана
@StringRes
private fun symbolicLinkDescriptionFormatRes(problem: SymbolicLinkTargetProblem?): Int =
    when (problem) {
        null -> R.string.file_item_description_symbolic_link_format
        SymbolicLinkTargetProblem.NOT_FOUND -> R.string.file_item_description_broken_symbolic_link_format
        SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE -> R.string.file_item_description_symbolic_link_outside_archive_format
        SymbolicLinkTargetProblem.LOOP -> R.string.file_item_description_symbolic_link_loop_format
        SymbolicLinkTargetProblem.ACCESS_DENIED -> R.string.file_item_description_symbolic_link_access_denied_format
    }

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
private fun rememberFileItemUi(file: FileItem, isDescriptionShown: Boolean = true): FileItemUi {
    val context = LocalContext.current
    // Не через context: lint, смена конфигурации. Без описания — не нужны: дата и размер — заметная часть построения строки
    val separator = if (isDescriptionShown) stringResource(R.string.file_item_description_separator) else ""
    // У ссылки — «→ цель» или причина; без доступа к цели — серым, как у рабочей: ссылка не битая
    val linkFormat = if (isDescriptionShown) {
        stringResource(symbolicLinkDescriptionFormatRes(file.symbolicLinkTargetProblem))
    } else {
        ""
    }
    return remember(file, isDescriptionShown, separator, linkFormat) {
        val attributes = file.attributes
        val isDirectory = attributes.isDirectory
        val linkTarget = file.symbolicLinkTarget
        val isBrokenLink = file.isBrokenSymbolicLink
        val description = when {
            !isDescriptionShown -> null
            linkTarget != null -> linkFormat.format(linkTarget)
            isDirectory -> null
            else -> {
                val lastModificationTime = attributes.lastModifiedTime().toInstant().formatShort(context)
                val size = attributes.fileSize.formatHumanReadable(context)
                listOf(lastModificationTime, size).joinToString(separator)
            }
        }
        val badgeRes = if (file.attributesNoFollowLinks.isSymbolicLink) {
            if (isBrokenLink) {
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
    val targetPath = file.symbolicLinkTargetDisplayPath(target)
    val formatRes = symbolicLinkDescriptionFormatRes(file.symbolicLinkTargetProblem)
    if (file.isBrokenSymbolicLink) return FileItemMenuHeader(targetPath, formatRes, true, null)
    // Без доступа к цели — тоже переход: папку с целью, может быть, открыть можно
    return FileItemMenuHeader(targetPath, formatRes, false) { listener.navigateToSymbolicLinkTarget(file) }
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
            modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.extraSmall),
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
            .alpha(if (isEnabled) 1f else MFTLRS_DISABLED_ALPHA)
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
                indication = if (contextMenu.isLifted) null else LocalIndication.current, // поднят — без подсветки
                enabled = isEnabled,
                hapticFeedbackEnabled = false, // вибрация — при подъёме элемента (MftlrsContextMenuSource.open)
                onLongClick = liftMenu,
                onClick = onClick,
            ),
    ) {
        content()

        Box(modifier = Modifier.offset { menuOffset }) { // точка нажатия — якорь меню
            MftlrsDropdownMenu(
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
        MftlrsDropdownMenuItem(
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
            MftlrsMenuItem(
                textRes = item.action.titleRes,
                iconRes = item.action.iconRes,
                onClick = {
                    onDismiss()
                    item.onClick()
                },
                isDestructive = item.action.isDestructive,
            )
        }
    }
}

@Composable
private fun MenuGroupDivider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
}

// Ряд кнопок над пунктами меню — одни значки, без подписей (проба, владелец, 2026-11-30), крупнее значков пунктов, как
// в островке выделения; название — для TalkBack и в подсказке. Четыре места одной ширины: кнопок три (битая ссылка) —
// последнее место пустое, остальные не сдвигаются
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
        repeat(MENU_ROW_SLOT_COUNT) { index ->
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                items.getOrNull(index)?.let { item ->
                    MftlrsIconButton(
                        onClick = {
                            onDismiss()
                            item.onClick()
                        },
                        label = stringResource(item.action.titleRes),
                        modifier = Modifier.size(ISLAND_BUTTON_SIZE), // как кнопки островка выделения
                    ) {
                        Icon(
                            painter = painterResource(item.action.iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(ISLAND_ICON_SIZE),
                        )
                    }
                }
            }
        }
    }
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
    val shape = MaterialTheme.shapes.small

    if (ui.isDirectory) {
        Image(
            painter = fileIconPainter(R.drawable.file_directory_thumbnail, FileIconPlace.THUMBNAIL),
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
            val iconPainter = fileIconPainter(ui.iconRes, FileIconPlace.LARGE_ICON)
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
                    painter = fileIconPainter(ui.iconRes, FileIconPlace.LARGE_ICON),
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
                    color = MaterialTheme.colorScheme.outlineVariant,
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
                painter = fileIconPainter(ui.iconRes, FileIconPlace.ICON),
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
                painter = fileIconPainter(ui.badgeRes, FileIconPlace.BADGE),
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
    Text(
        text = stringResource(header.formatRes, header.targetPath),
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
        listOf(FileItemMenuAction.SELECT),
        listOf(FileItemMenuAction.OPEN_WITH),
        listOf(FileItemMenuAction.CREATE_LINK),
        listOf(FileItemMenuAction.ARCHIVE),
        listOf(
            FileItemMenuAction.COPY_PATH,
            FileItemMenuAction.CREATE_SHORTCUT,
            FileItemMenuAction.PROPERTIES,
        ),
        listOf(FileItemMenuAction.DELETE),
    ).map { group -> group.map { FileItemMenuItem(it) {} } },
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

// Меню файла, как в MftlrsContextMenuHost: ширина MFTLRS_MENU_WIDTH, форма MFTLRS_MENU_SHAPE
@Preview(name = "Меню файла", locale = "ru")
@Composable
private fun FileItemMenuPreview() {
    MftlrsTheme(darkTheme = false) {
        Surface(
            shape = MFTLRS_MENU_SHAPE,
            color = MenuDefaults.containerColor,
        ) {
            Column(
                modifier = Modifier
                    .width(MFTLRS_MENU_WIDTH)
                    .padding(vertical = 8.dp),
            ) {
                FileItemMenuContent(previewMenu) {}
            }
        }
    }
}
