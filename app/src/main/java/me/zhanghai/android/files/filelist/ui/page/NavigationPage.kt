/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.filelist.ui.LocalNavigationItemListener
import me.zhanghai.android.files.navigation.NavigationItem
import me.zhanghai.android.files.navigation.NavigationItemListLiveData
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.valueCompat

// Размеры строк сняты со старой боковой панели (Widget.MaterialFiles.Material3.NavigationView)
private val VERTICAL_PADDING = 8.dp // design_navigation_padding_bottom
private val ITEM_INSET = 12.dp // отступ «таблетки» от краёв панели
// Внутри «таблетки»: иконка — на MFTLRS_SIDE_PADDING от края панели; у кнопки «Изменить» свои 12 dp вокруг значка
private val ITEM_CONTENT_INSET = MFTLRS_SIDE_PADDING - ITEM_INSET
private val ICON_SIZE = 24.dp
private val DIVIDER_VERTICAL_PADDING = 8.dp // design_navigation_separator_vertical_padding
private val SUBTITLE_TEXT_SIZE = 10.sp // itemSubtitleTextSize
private val SUBTITLE_LINE_HEIGHT = 14.sp // у TextView высота строки шла от шрифта 10sp, а не от bodyMedium

// Места главного экрана (хранилища, папки, закладки, пункты) — корень стека мест (FileListViewModel.navigationStack). В
// узком окне — панель снизу на всю высоту, её открывает FAB; в широком — постоянная панель слева
// (FileListNavigation). Без заголовка: в панели снизу шапки нет, только ручка. Пункты-страницы («О программе»)
// открываются в этом же стеке — через NavigationItem.Listener
@Parcelize
internal data object NavigationPage : MftlrsPage {
    override val height: MftlrsPageHeight
        get() = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val listener = LocalNavigationItemListener.current
        val items by NavigationItemListLiveData.observeAsState(NavigationItemListLiveData.valueCompat)
        val currentPath by screen.currentPathLiveData.observeAsState()
        val checked = remember(items, currentPath) { items.map { it?.isChecked(listener) == true } }
        // Переживает переезд панель снизу ↔ панель слева
        val listState = rememberMftlrsPageObject("list") { LazyListState() }

        NavigationPageContent(
            items = items,
            checked = checked,
            listState = listState,
            // В постоянной панели отступ сверху свой; в панели снизу сверху — ручка. Снизу — и под панель навигации
            contentPadding = PaddingValues(
                top = if (isWide) VERTICAL_PADDING else 0.dp,
                bottom = VERTICAL_PADDING + contentPadding.calculateBottomPadding(),
            ),
            onClick = { it.onClick(listener) },
            onEdit = { it.onEdit(listener) },
        )
    }
}

// Список пунктов; разделители — null в списке
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NavigationPageContent(
    items: List<NavigationItem?>,
    checked: List<Boolean>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onClick: (NavigationItem) -> Unit,
    onEdit: (NavigationItem) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true } // панель снизу — слой вне FileListScreen
            .testTag("navigation"), // id контейнера навигации в дереве accessibility
        state = listState,
        contentPadding = contentPadding,
    ) {
        itemsIndexed(items) { index, item ->
            if (item != null) {
                NavigationRow(item, checked[index], onClick = { onClick(item) }, onEdit = { onEdit(item) })
            } else {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = DIVIDER_VERTICAL_PADDING),
                )
            }
        }
    }
}

// Пункт: иконка и заголовок с подзаголовком в «таблетке», выбранный — на secondaryContainer
@Composable
private fun NavigationRow(
    item: NavigationItem,
    isChecked: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    val title = remember(item) { item.getTitle(context) }
    val subtitle = remember(item) { item.getSubtitle(context) } // свободное место хранилища — считается здесь
    val colorScheme = MaterialTheme.colorScheme
    val contentColor = if (isChecked) colorScheme.onSecondaryContainer else colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(MFTLRS_ROW_MIN_HEIGHT)
            .padding(horizontal = ITEM_INSET)
            .clip(CircleShape)
            .background(if (isChecked) colorScheme.secondaryContainer else Color.Transparent)
            .semantics { selected = isChecked }
            .clickable(onClick = onClick)
            .padding(start = ITEM_CONTENT_INSET, end = if (item.isEditable) 0.dp else ITEM_CONTENT_INSET),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(item.iconRes!!),
            contentDescription = null,
            modifier = Modifier.size(ICON_SIZE),
            tint = contentColor,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = MFTLRS_ICON_TEXT_GAP),
        ) {
            Text(
                text = title,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = if (isChecked) colorScheme.onSecondaryContainer else colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = SUBTITLE_TEXT_SIZE,
                        lineHeight = SUBTITLE_LINE_HEIGHT,
                    ),
                )
            }
        }
        if (item.isEditable) { // TODO(mftlrs): временно — изменение хранилища и закладки без долгого нажатия
            MftlrsIconButton(onClick = onEdit) {
                Icon(
                    painter = painterResource(R.drawable.edit_icon),
                    contentDescription = stringResource(R.string.edit),
                    tint = contentColor,
                )
            }
        }
    }
}

// Панель снизу: без шапки, только ручка
@PreviewLightDark
@Composable
private fun NavigationPageSheetPreview() {
    val items = listOf(
        PreviewItem(
            R.drawable.sd_card_icon_white_24dp,
            "Internal storage",
            stringResource(R.string.navigation_storage_subtitle_format, "12 GB", "64 GB"),
            isEditable = true,
        ),
        PreviewItem(R.drawable.add_icon_white_24dp, stringResource(R.string.navigation_add_storage)),
        null,
        PreviewItem(R.drawable.download_icon_white_24dp, stringResource(R.string.navigation_standard_directory_downloads)),
        PreviewItem(R.drawable.camera_icon_white_24dp, stringResource(R.string.navigation_standard_directory_dcim)),
        null,
        PreviewItem(R.drawable.settings_icon_white_24dp, stringResource(R.string.navigation_settings)),
        PreviewItem(R.drawable.about_icon_white_24dp, stringResource(R.string.navigation_about)),
    )

    PagePreview(title = null, isDialog = false) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            NavigationPageContent(
                items = items,
                checked = items.mapIndexed { index, _ -> index == 0 },
                listState = rememberLazyListState(),
                contentPadding = PaddingValues(bottom = VERTICAL_PADDING),
                onClick = {},
                onEdit = {},
            )
        }
    }
}

private class PreviewItem(
    override val iconRes: Int,
    private val title: String,
    private val subtitle: String? = null,
    override val isEditable: Boolean = false,
) : NavigationItem() {
    override val id: Long = title.hashCode().toLong()

    override fun getTitle(context: Context): String = title

    override fun getSubtitle(context: Context): String? = subtitle

    override fun onClick(listener: Listener) {}
}
