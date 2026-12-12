/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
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
import kotlin.math.roundToInt

// Хлебные крошки главного экрана — перенос BreadcrumbLayout и menu/file_list_breadcrumb.xml

private val ROW_HEIGHT = 36.dp // было 48: экономим высоту экрана
private val ITEM_HEIGHT = 32.dp
private val ITEM_PADDING_START = 12.dp
private val ICON_SIZE = 20.dp // значок хранилища первой крошки: по высоте с текстом 14 sp
private val BADGE_SIZE = 16.dp // значок ссылки или архива перед именем — как бейдж ссылки в списке
private val BADGE_PADDING_END = 4.dp
private const val SELECTION_MOVE_MILLIS = 250 // полоска и цвет текущей крошки переходят к новой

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
    val underlineWidths = remember { mutableStateMapOf<Path, Int>() } // ширина полоски крошки, px
    var underlineMove by remember { mutableFloatStateOf(1f) } // 0 — полоска у прежней крошки, 1 — у текущей
    var underlineFrom by remember { mutableStateOf<Path?>(null) }
    var underlineTo by remember { mutableStateOf<Path?>(null) } // крошка, к которой едет полоска; null — текущая
    val paths = data?.paths
    val selectedPath = data?.let { it.paths[it.selectedIndex] }

    // Ключ — ряд и текущая крошка, не data: та приходит заново и без перехода (проверка ссылок в фоне), перезапуск
    // оборвал бы переезд и поставил полоску на место рывком
    LaunchedEffect(paths, selectedPath) {
        if (data == null || paths == null || selectedPath == null) return@LaunchedEffect
        underlineWidths.keys.retainAll(paths.toSet())

        // Полоска переезжает, только если прежняя крошка осталась в ряду: вглубь, вверх, тап по крошке. Ряд сменился
        // целиком (место, «Перейти к…», поиск) — сразу на месте, иначе пролетела бы через весь экран. Откуда, куда и
        // доля — подряд, без приостановки: иначе кадр с новой «откуда» и старой долей 1 — полоска мелькнула бы у цели
        val previous = underlineTo
        val isAlongRow = previous != null && previous != selectedPath && previous in paths
        underlineFrom = if (isAlongRow) previous else null
        underlineTo = selectedPath
        underlineMove = if (isAlongRow) 0f else 1f
        if (isAlongRow) {
            launch { animate(0f, 1f, animationSpec = tween(SELECTION_MOVE_MILLIS)) { value, _ -> underlineMove = value } }
        }

        // Выбранная крошка — к левому краю; первый раз без анимации, дальше плавно, как в BreadcrumbLayout
        if (isFirstScroll) {
            listState.scrollToItem(data.selectedIndex)
        } else {
            listState.animateScrollToItem(data.selectedIndex)
        }
        isFirstScroll = false
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT),
    ) {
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
                    onUnderlineWidth = { underlineWidths[path] = it },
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
        if (data != null) {
            // До запуска эффекта ряд уже новый, а полоска ещё у прежней крошки (underlineTo): нарисовать её сразу у
            // текущей — кадр у цели, потом скачок назад к началу переезда
            val to = underlineTo?.takeIf { it in data.paths } ?: data.paths[data.selectedIndex]
            BreadcrumbUnderline(data, listState, underlineWidths, underlineFrom, to) { underlineMove }
        }
    }
}

// Полоска текущей крошки — одна на ряд, поверх него: переезжает от прежней крошки к текущей и меняет ширину под её
// имя, ряд при этом прокручивается. Вне крошек: поднятая для меню крошка уходит без полоски. Перестраивается только
// она — каждый кадр переезда и прокрутки ряда
@Composable
private fun BoxScope.BreadcrumbUnderline(
    data: BreadcrumbData,
    listState: LazyListState,
    widths: Map<Path, Int>,
    from: Path?,
    to: Path,
    move: () -> Float,
) {
    val density = LocalDensity.current
    val itemPaddingStart = with(density) { ITEM_PADDING_START.roundToPx() }

    // Начало и ширина полоски крошки в ряду, px; крошка за краем ряда — полоска за тем же краем
    fun underline(path: Path): Pair<Float, Float>? {
        val width = widths[path] ?: return null
        val index = data.paths.indexOf(path)
        val layoutInfo = listState.layoutInfo
        val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        val start = when {
            item != null -> item.offset - layoutInfo.viewportStartOffset + itemPaddingStart
            index < (layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0) -> -width
            else -> layoutInfo.viewportSize.width
        }
        return start.toFloat() to width.toFloat()
    }

    val toUnderline = underline(to) ?: return
    val fromUnderline = from?.let { underline(it) } ?: toUnderline
    val fraction = move()
    val start = lerp(fromUnderline.first, toUnderline.first, fraction)
    val width = lerp(fromUnderline.second, toUnderline.second, fraction)
    TabRowDefaults.PrimaryIndicator(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .offset { IntOffset(start.roundToInt(), 0) },
        width = with(density) { width.toDp() },
    )
}

// Крошка: имя и стрелка (кроме последней). Активная (текущая папка) — имя цвета primary и полоска под ним, как у
// выбранной вкладки «Свойств»; без фона, как включённые кнопки (decisions.md). Полоску рисует ряд, крошка сообщает её
// ширину (onUnderlineWidth). Крошка — символическая ссылка или корень архива: значок перед именем, полоска активной —
// под значком и именем. Долгое нажатие пальцем — как у файла: крошка поднимается над затемнённым экраном карточкой,
// меню у неё, в широком окне — у места нажатия (MftlrsContextMenuHost); мышью (и без слоя — превью) — меню под
// крошкой, без подъёма и вибрации
@Composable
private fun BreadcrumbItem(
    name: String,
    @DrawableRes iconRes: Int?, // вместо имени; имя — для TalkBack
    @DrawableRes badgeRes: Int?, // перед именем: ссылка или архив

    isSelected: Boolean,
    isLast: Boolean,
    onUnderlineWidth: (Int) -> Unit, // px: значок перед именем и имя
    onClick: () -> Unit,
    onCopyPath: () -> Unit,
    onOpenInNewTask: () -> Unit,
    onShowProperties: () -> Unit,
    onNavigateToRealPath: (() -> Unit)?, // null — путь реальный, пункта нет
) {
    var isMenuExpanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val contextMenu = rememberMftlrsContextMenuSource(interactionSource, isEnabled = true)
    // Текст без фона — бледнеет; подложка наведения и рамка фокуса — прямоугольник со скруглением, не таблетка
    val pressFade = mftlrsPressFade(MaterialTheme.shapes.small)
    val density = LocalDensity.current
    val colorScheme = MaterialTheme.colorScheme
    val badgeWidth = if (badgeRes != null) with(density) { (BADGE_SIZE + BADGE_PADDING_END).roundToPx() } else 0

    // Во всю высоту ряда: полоска активной — у нижнего края, как у вкладок «Свойств»
    Box(
        modifier = Modifier.height(ROW_HEIGHT),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .height(ITEM_HEIGHT)
                .mftlrsContextMenuSource(contextMenu)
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
            val nameColor by animateColorAsState(
                if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                tween(SELECTION_MOVE_MILLIS),
            )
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
                        .onSizeChanged { onUnderlineWidth(badgeWidth + it.width) },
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
                    onTextLayout = { onUnderlineWidth(badgeWidth + it.size.width) },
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
