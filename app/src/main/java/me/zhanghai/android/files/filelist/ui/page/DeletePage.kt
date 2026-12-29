/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.SelectionCounts
import me.zhanghai.android.files.filelist.deleteSummary
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.filelist.ui.selectionCountsText
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT

// «Удалить» в меню файла и в островке выделения: сколько чего («2 папки, 3 файла, 1 ссылка»), путь общей папки, список
// всего отмеченного (значок и имя; у ссылки — цель; из разных папок — путь у каждой строки), пометки про папки, ссылки
// и что удалённое не вернуть. Список прокручивается в рамке, кнопки на месте (BOUNDED). Вложенное не считается. Файлы —
// из FileListViewModel.filesToDelete (FileItemSet в Parcel не кладём), снимок при открытии. «Отмена» — ничего не
// удалено, выделение осталось
@Parcelize
internal data object DeletePage : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.BOUNDED

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.delete)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val files = rememberMftlrsPageObject("files") { screen.filesToDelete }
        val summary = remember(files) { deleteSummary(files) }
        val rows = remember(files) {
            files.map { file ->
                DeleteRow(
                    name = file.name,
                    iconRes = file.mimeType.iconRes,
                    linkTarget = file.symbolicLinkTarget.takeIf { file.attributesNoFollowLinks.isSymbolicLink },
                    parent = if (summary.commonParent == null) file.path.parent?.toUserFriendlyString() else null,
                )
            }
        }

        DeletePageContent(
            counts = summary.counts,
            location = summary.commonParent?.toUserFriendlyString(),
            rows = rows,
            buttonsInRow = isWide, // в широком окне ниже: телефон в альбомной — место списку
            onDelete = {
                screen.deleteFiles(files)
                close()
            },
            onCancel = { close() },
        )
    }
}

private class DeleteRow(
    val name: String,
    @DrawableRes val iconRes: Int,
    val linkTarget: String?, // ссылка: что в ней записано
    val parent: String?, // файлы из разных папок: путь папки этой строки
)

@Composable
private fun DeletePageContent(
    counts: SelectionCounts,
    location: String?, // путь общей папки; null — файлы из разных папок
    rows: List<DeleteRow>,
    buttonsInRow: Boolean,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.delete), MftlrsChoiceRole.DESTRUCTIVE, onDelete),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Column {
            Text(text = selectionCountsText(counts), style = MaterialTheme.typography.bodyLarge)
            if (location != null) {
                Text(
                    text = location,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(rows) { DeleteRowItem(it) }
        }
        Text(
            text = deleteNotes(counts),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

// Папки — с содержимым, ссылки — без целей, и что удалённое не вернуть
@Composable
private fun deleteNotes(counts: SelectionCounts): String =
    buildList {
        if (counts.directoryCount > 0) add(stringResource(R.string.file_delete_directories_note))
        if (counts.linkCount > 0) add(stringResource(R.string.file_delete_links_note))
        add(stringResource(R.string.file_delete_irreversible_note))
    }.joinToString(" ")

@Composable
private fun DeleteRowItem(row: DeleteRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painter = painterResource(row.iconRes), contentDescription = null, modifier = Modifier.size(24.dp))
        Column(modifier = Modifier.padding(start = MFTLRS_ICON_TEXT_GAP)) {
            Text(
                text = row.name,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            row.linkTarget?.let { SecondaryLine(stringResource(R.string.file_item_description_symbolic_link_format, it)) }
            row.parent?.let { SecondaryLine(it) }
        }
    }
}

@Composable
private fun SecondaryLine(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        style = MaterialTheme.typography.bodySmall,
    )
}

private val PREVIEW_ROWS = listOf(
    DeleteRow("Documents", R.drawable.file_directory_icon, null, null),
    DeleteRow("photo_2026-11-28.jpg", R.drawable.file_image_icon, null, null),
    DeleteRow("notes.txt", R.drawable.file_text_icon, null, null),
    DeleteRow("current", R.drawable.file_directory_icon, "/storage/emulated/0/Projects/2026", null),
)

@PreviewLightDark
@Composable
private fun DeletePageSheetPreview() {
    PagePreview(title = stringResource(R.string.delete), isDialog = false, hasCancel = true) {
        Box(modifier = Modifier.heightIn(max = PAGE_PREVIEW_FULL_HEIGHT)) {
            DeletePageContent(
                counts = SelectionCounts(directoryCount = 1, fileCount = 2, linkCount = 1),
                location = "/storage/emulated/0/Download",
                rows = PREVIEW_ROWS,
                buttonsInRow = false,
                onDelete = {},
                onCancel = {},
            )
        }
    }
}

// Результаты поиска: файлы из разных папок — путь у каждой строки
@PreviewLightDark
@Composable
private fun DeletePageSearchPreview() {
    PagePreview(
        title = stringResource(R.string.delete),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        Box(modifier = Modifier.heightIn(max = PAGE_PREVIEW_FULL_HEIGHT)) {
            DeletePageContent(
                counts = SelectionCounts(fileCount = 2),
                location = null,
                rows = listOf(
                    DeleteRow("notes.txt", R.drawable.file_text_icon, null, "/storage/emulated/0/Documents"),
                    DeleteRow("notes.txt", R.drawable.file_text_icon, null, "/storage/emulated/0/Download/old"),
                ),
                buttonsInRow = true,
                onDelete = {},
                onCancel = {},
            )
        }
    }
}
