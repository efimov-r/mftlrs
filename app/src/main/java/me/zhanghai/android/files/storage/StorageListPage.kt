/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsNavigationArrow
import me.zhanghai.android.files.ui.compose.MftlrsTextRow
import me.zhanghai.android.files.ui.compose.mftlrsReorderActions
import me.zhanghai.android.files.ui.compose.mftlrsReorderHandle
import me.zhanghai.android.files.ui.compose.mftlrsReorderItem
import me.zhanghai.android.files.ui.compose.rememberMftlrsReorderState
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_LIFTED
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.util.isMounted
import me.zhanghai.android.files.util.valueCompat

private val BOTTOM_PADDING = 8.dp
private val ICON_SIZE = 24.dp
// Ручка слева: касание 48 dp, значок — на линии отступа от края, поэтому касание выходит за отступ строки
private val HANDLE_SHIFT = (MFTLRS_ROW_MIN_HEIGHT - ICON_SIZE) / 2
// После ручки — значок типа, его начало — как у значка «Добавить хранилище…»
private val HANDLE_TO_ICON_GAP = MFTLRS_ICON_TEXT_GAP - HANDLE_SHIFT

private const val ADD_KEY = "add"

// Хранилища панели мест — страница поверх настроек: ручка слева (порядок перетаскиванием), значок, название, вторая
// строка — путь или адрес (у сервера с протоколом), у «Внешнего хранилища» — подключённые тома, у Android/data и obb —
// каким путём откроется, у скрытого — «Скрыто в панели мест» и всё бледно; стрелка справа — тап открывает страницу
// хранилища. Последняя строка — «Добавить хранилище…»
@Parcelize
internal data object StorageListPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.storage_list_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val storages by Settings.STORAGES.observeAsState(Settings.STORAGES.valueCompat)
        val volumes by StorageVolumeListLiveData.observeAsState(StorageVolumeListLiveData.valueCompat)
        DocumentTreeNames.changes.observeAsState().value // имя папки из другого приложения пришло — строки заново
        val closedFolderAccess by Settings.CLOSED_FOLDER_ACCESS.observeAsState(Settings.CLOSED_FOLDER_ACCESS.valueCompat)
        val accesses = produceState(emptyMap<Long, AndroidAppDirectoryAccess>(), storages, closedFolderAccess) {
            value = withContext(Dispatchers.IO) {
                storages.filterIsInstance<AndroidAppDirectory>().associate { it.id to it.getAccess() }
            }
        }.value
        val listState = rememberMftlrsPageObject("list") { LazyListState() } // переживает переезд панель ↔ диалог

        val hiddenText = stringResource(R.string.storage_hidden)
        val notConnectedText = stringResource(R.string.storage_not_connected)
        val accessTexts = AndroidAppDirectoryAccess.entries.associateWith { androidAppDirectoryAccessText(it) }
        val mountedPaths = volumes.filter { !it.isPrimary && it.isMounted }.map { it.pathCompat }
        val rows = storages.map { storage ->
            val detail = when {
                !storage.isVisible -> hiddenText
                storage is ExternalStorageVolumes -> mountedPaths.joinToString(", ").ifEmpty { notConnectedText }
                storage is AndroidAppDirectory -> accesses[storage.id]?.let { accessTexts[it] } ?: storage.linuxPath
                else -> storageListDetail(storage, context)
            }
            StorageRow(storage.id, storage.iconRes, storage.getName(context), detail, storage.isVisible)
        }

        StorageListPageContent(
            rows = rows,
            listState = listState,
            bottomInset = contentPadding.calculateBottomPadding(),
            onOpen = { open(StoragePage(it)) },
            onMove = { from, to -> Storages.move(from, to) },
            onAdd = { open(AddStoragePage) },
        )
    }
}

// Строка хранилища готовыми значениями: имя основного тома и пути отдаёт система
private data class StorageRow(
    val id: Long,
    @DrawableRes val iconRes: Int,
    val name: String,
    val detail: String,
    val isVisible: Boolean,
)

@Composable
private fun StorageListPageContent(
    rows: List<StorageRow>,
    listState: LazyListState,
    bottomInset: Dp, // под панель навигации: прокрутка уходит под неё
    onOpen: (id: Long) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onAdd: () -> Unit,
) {
    val reorder = rememberMftlrsReorderState(listState, onMove)
    val arranged = reorder.arrange(rows) { it.id }
    val moveUpLabel = stringResource(R.string.reorder_move_up)
    val moveDownLabel = stringResource(R.string.reorder_move_down)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = BOTTOM_PADDING + bottomInset),
    ) {
        items(arranged, key = { it.id }) { row ->
            StorageItemRow(
                row = row,
                isLifted = reorder.isLifted(row.id),
                modifier = mftlrsReorderItem(reorder, row.id)
                    .mftlrsReorderActions(reorder, row.id, moveUpLabel, moveDownLabel),
                handleModifier = Modifier.mftlrsReorderHandle(reorder, row.id),
                onClick = { onOpen(row.id) },
            )
        }
        item(key = ADD_KEY) {
            MftlrsTextRow(
                text = stringResource(R.string.navigation_add_storage),
                onClick = onAdd,
                modifier = Modifier.animateItem(),
                leading = {
                    Spacer(modifier = Modifier.width(ICON_SIZE + MFTLRS_ICON_TEXT_GAP)) // под ручкой строк выше
                    RowIcon(R.drawable.add_icon_white_24dp)
                },
            )
        }
    }
}

// Ручка, значок, название, вторая строка в одну строку, стрелка. Поднятая — на подложке с тенью поверх соседних
@Composable
private fun StorageItemRow(
    row: StorageRow,
    isLifted: Boolean,
    modifier: Modifier,
    handleModifier: Modifier,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium

    CompositionLocalProvider(
        LocalContentColor provides if (row.isVisible) colorScheme.onSurface else colorScheme.onSurfaceVariant,
    ) {
        MftlrsTextRow(
            text = row.name,
            onClick = onClick,
            modifier = if (isLifted) {
                modifier
                    .shadow(MFTLRS_ELEVATION_LIFTED, shape)
                    .background(colorScheme.surfaceBright, shape)
            } else {
                modifier
            },
            supportingText = row.detail,
            supportingMaxLines = 1,
            leading = {
                Box(
                    modifier = Modifier
                        .layout { measurable, constraints -> // касание — от края строки, место — от её отступа
                            val placeable = measurable.measure(constraints)
                            val shift = HANDLE_SHIFT.roundToPx()
                            layout(placeable.width - shift, placeable.height) { placeable.place(-shift, 0) }
                        }
                        .size(MFTLRS_ROW_MIN_HEIGHT)
                        .then(handleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    RowIcon(R.drawable.drag_handle_icon_white_24dp)
                }
                Spacer(modifier = Modifier.width(HANDLE_TO_ICON_GAP))
                RowIcon(row.iconRes, modifier = if (row.isVisible) Modifier else Modifier.alpha(MFTLRS_DISABLED_ALPHA))
            },
            trailing = { MftlrsNavigationArrow() },
        )
    }
}

@Composable
private fun RowIcon(@DrawableRes iconRes: Int, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(iconRes),
        contentDescription = null,
        modifier = modifier,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val PREVIEW_ROWS = listOf(
    StorageRow(1, R.drawable.device_icon_white_24dp, "Root", "/", isVisible = true),
    StorageRow(2, R.drawable.sd_card_icon_white_24dp, "Внутренняя память", "/storage/emulated/0", isVisible = true),
    StorageRow(3, R.drawable.sd_card_icon_white_24dp, "Внешнее хранилище", "Не подключено", isVisible = true),
    StorageRow(4, R.drawable.directory_icon_white_24dp, "Android/data", "Скрыто в панели мест", isVisible = false),
    StorageRow(5, R.drawable.computer_icon_white_24dp, "NAS", "SMB · nas.local/share", isVisible = true),
)

// Панель снизу: поверх настроек, «←»
@PreviewLightDark
@Composable
private fun StorageListPageSheetPreview() {
    PagePreview(title = stringResource(R.string.storage_list_title), isDialog = false, hasBack = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            StorageListPageContent(PREVIEW_ROWS, rememberLazyListState(), 0.dp, {}, { _, _ -> }, {})
        }
    }
}

// Диалог поверх панели мест слева: под настройками, «←»
@PreviewLightDark
@Composable
private fun StorageListPageDialogPreview() {
    PagePreview(title = stringResource(R.string.storage_list_title), isDialog = true, hasBack = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            StorageListPageContent(PREVIEW_ROWS, rememberLazyListState(), 0.dp, {}, { _, _ -> }, {})
        }
    }
}
