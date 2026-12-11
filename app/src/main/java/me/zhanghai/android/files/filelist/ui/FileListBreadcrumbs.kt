/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.data.BreadcrumbData
import me.zhanghai.android.files.ui.compose.MftlrsContextMenuSourceKind
import me.zhanghai.android.files.ui.compose.MftlrsDropdownMenu
import me.zhanghai.android.files.ui.compose.MftlrsMenuItem
import me.zhanghai.android.files.ui.compose.mftlrsContextMenuSource
import me.zhanghai.android.files.ui.compose.mftlrsPressFade
import me.zhanghai.android.files.ui.compose.rememberMftlrsContextMenuSource

// Хлебные крошки главного экрана — перенос BreadcrumbLayout и menu/file_list_breadcrumb.xml

private val ROW_HEIGHT = 36.dp // было 48: экономим высоту экрана
private val ITEM_HEIGHT = 32.dp
private val ITEM_PADDING_START = 12.dp
private val ICON_SIZE = 20.dp // значок хранилища первой крошки: по высоте с текстом 14 sp
private val BADGE_SIZE = 16.dp // значок ссылки или архива перед именем — как бейдж ссылки в списке
private val BADGE_PADDING_END = 4.dp

@Composable
internal fun FileListBreadcrumbs(
    data: BreadcrumbData?,
    onNavigate: (Path) -> Unit,
    onCopyPath: (Path) -> Unit,
    onOpenInNewTask: (Path) -> Unit,
    onShowProperties: (Path) -> Unit,
    onNavigateToRealPath: (Path) -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var isFirstScroll by remember { mutableStateOf(true) }

    // Выбранная крошка — к левому краю; первый раз без анимации, дальше плавно, как в BreadcrumbLayout
    LaunchedEffect(data) {
        if (data == null) return@LaunchedEffect
        if (isFirstScroll) {
            listState.scrollToItem(data.selectedIndex)
        } else {
            listState.animateScrollToItem(data.selectedIndex)
        }
        isFirstScroll = false
    }

    LazyRow(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT),
        // Текст первой крошки — под заголовком верхней панели, у края экрана
        contentPadding = PaddingValues(
            start = dimensionResource(R.dimen.screen_edge_margin) - ITEM_PADDING_START,
            end = dimensionResource(R.dimen.screen_edge_margin_minus_12dp),
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data == null) return@LazyRow
        itemsIndexed(data.paths) { index, path ->
            BreadcrumbItem(
                name = data.nameProducers[index](context),
                // Первая — хранилище, его имя в заголовке экрана: здесь только значок, влезает больше крошек
                iconRes = if (index == 0) data.root?.iconRes else null,
                // Архив — тем же значком, что у файла-архива в списке
                badgeRes = when (index) {
                    in data.linkIndexes -> R.drawable.symbolic_link_badge_icon_18dp
                    in data.archiveIndexes -> R.drawable.file_archive_icon
                    else -> null
                },
                isSelected = index == data.selectedIndex,
                isLast = index == data.paths.lastIndex,
                onClick = {
                    if (index == data.selectedIndex) {
                        scope.launch { listState.animateScrollToItem(index) }
                    } else {
                        onNavigate(path)
                    }
                },
                onCopyPath = { onCopyPath(path) },
                onOpenInNewTask = { onOpenInNewTask(path) },
                onShowProperties = { onShowProperties(path) },
                // У крошки-ссылки и всех правее неё путь не реальный
                onNavigateToRealPath = if (data.isBelowLink(index)) ({ onNavigateToRealPath(path) }) else null,
            )
        }
    }
}

// Крошка: имя и стрелка (кроме последней). Активная (текущая папка) — имя цвета primary и полоска под ним, как у
// выбранной вкладки «Свойств»; без фона, как включённые кнопки (decisions.md). Крошка — символическая ссылка или корень
// архива: значок перед именем, полоска активной — под значком и именем. Долгое нажатие пальцем — как у файла: крошка поднимается над затемнённым экраном карточкой, меню
// у неё, в широком окне — у места нажатия (MftlrsContextMenuHost); мышью (и без слоя — превью) — меню под крошкой, без
// подъёма и вибрации
@Composable
private fun BreadcrumbItem(
    name: String,
    @DrawableRes iconRes: Int?, // вместо имени; имя — для TalkBack
    @DrawableRes badgeRes: Int?, // перед именем: ссылка или архив

    isSelected: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    onCopyPath: () -> Unit,
    onOpenInNewTask: () -> Unit,
    onShowProperties: () -> Unit,
    onNavigateToRealPath: (() -> Unit)?, // null — путь реальный, пункта нет
) {
    var isMenuExpanded by remember { mutableStateOf(false) }
    var nameWidth by remember { mutableStateOf(0.dp) } // ширина полоски под именем активной
    val interactionSource = remember { MutableInteractionSource() }
    val contextMenu = rememberMftlrsContextMenuSource(interactionSource, isEnabled = true)
    val pressFade = mftlrsPressFade(RectangleShape) // текст без фона — бледнеет; наведение и фокус — по форме крошки
    val density = LocalDensity.current
    val colorScheme = MaterialTheme.colorScheme

    // Во всю высоту ряда: полоска активной — у нижнего края, как у вкладок «Свойств»
    Box(
        modifier = Modifier.height(ROW_HEIGHT),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .height(ITEM_HEIGHT)
                .mftlrsContextMenuSource(contextMenu)
                .clip(CircleShape) // форма подсветки наведения и фокуса
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = if (contextMenu.isLifted) null else pressFade, // поднята — не бледнеет
                    hapticFeedbackEnabled = false, // вибрация — при подъёме крошки (MftlrsContextMenuSource.open)
                    onLongClick = {
                        val kind = MftlrsContextMenuSourceKind.CHIP
                        val isLifted = contextMenu.open(contextMenu.pressPosition, kind) { close ->
                            BreadcrumbMenuContent(
                                close, onCopyPath, onOpenInNewTask, onShowProperties, onNavigateToRealPath,
                            )
                        }
                        if (!isLifted) isMenuExpanded = true
                    },
                    onClick = onClick,
                )
                .padding(start = ITEM_PADDING_START, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val nameColor = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant
            val nameModifier = Modifier.padding(end = if (isLast) 8.dp else 4.dp) // у стрелки было marginStart -4dp
            if (badgeRes != null) {
                Icon(
                    painter = painterResource(badgeRes),
                    contentDescription = null, // ссылка ли, архив ли — для TalkBack не важно, имя есть
                    modifier = Modifier
                        .padding(end = BADGE_PADDING_END)
                        .size(BADGE_SIZE),
                    tint = nameColor,
                )
            }
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = name,
                    modifier = nameModifier
                        .size(ICON_SIZE)
                        .onSizeChanged { nameWidth = with(density) { it.width.toDp() } },
                    tint = nameColor,
                )
            } else {
                Text(
                    text = name,
                    modifier = nameModifier,
                    color = nameColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, // TextAppearance.Design.Tab: 14sp, medium
                    onTextLayout = { nameWidth = with(density) { it.size.width.toDp() } },
                )
            }
            if (!isLast) {
                Icon(
                    painter = painterResource(R.drawable.arrow_end_icon_white_24dp),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                )
            }
        }
        // Вне Row: поднятая для меню крошка уходит без полоски. Со значком перед именем полоска — под значком и именем
        if (isSelected) {
            val badgeWidth = if (badgeRes != null) BADGE_SIZE + BADGE_PADDING_END else 0.dp
            TabRowDefaults.PrimaryIndicator(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = ITEM_PADDING_START),
                width = badgeWidth + nameWidth,
            )
        }
        MftlrsDropdownMenu(
            expanded = isMenuExpanded,
            onDismissRequest = { isMenuExpanded = false },
        ) {
            BreadcrumbMenuContent(
                { isMenuExpanded = false }, onCopyPath, onOpenInNewTask, onShowProperties, onNavigateToRealPath,
            )
        }
    }
}

// Пункты меню крошки; значки — те же, что у этих действий в ⋮ сверху и в меню файла. Пункт сначала закрывает меню, потом
// действует. «Перейти к реальному пути» — первым: у крошки-ссылки это главное действие
@Composable
private fun BreadcrumbMenuContent(
    onDismiss: () -> Unit,
    onCopyPath: () -> Unit,
    onOpenInNewTask: () -> Unit,
    onShowProperties: () -> Unit,
    onNavigateToRealPath: (() -> Unit)?,
) {
    if (onNavigateToRealPath != null) {
        MftlrsMenuItem(
            textRes = R.string.file_list_breadcrumb_action_navigate_to_real_path,
            iconRes = R.drawable.symbolic_link_badge_icon_18dp,
            onClick = {
                onDismiss()
                onNavigateToRealPath()
            },
        )
    }
    MftlrsMenuItem(
        textRes = R.string.file_list_breadcrumb_action_copy_path,
        iconRes = R.drawable.link_icon_control_normal_24dp,
        onClick = {
            onDismiss()
            onCopyPath()
        },
    )
    MftlrsMenuItem(
        textRes = R.string.file_list_breadcrumb_action_open_in_new_task,
        iconRes = R.drawable.open_in_new_icon_control_normal_24dp,
        onClick = {
            onDismiss()
            onOpenInNewTask()
        },
    )
    MftlrsMenuItem(
        textRes = R.string.file_item_action_properties,
        iconRes = R.drawable.information_icon_white_24dp,
        onClick = {
            onDismiss()
            onShowProperties()
        },
    )
}
