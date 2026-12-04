/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsRadioRow
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberIsMftlrsPageTransitionFinished
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.util.valueCompat

private val BOTTOM_PADDING = 8.dp
private const val ROWS_ABOVE_SELECTED = 2 // при открытии выбранная — не у самого края

// Кодировка имён файлов в архивах — страница поверх настроек: все кодировки Java по имени, выбор — сразу и назад
@Parcelize
internal data object ArchiveEncodingPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.settings_archive_file_name_encoding_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        // Список — после сдвига: ~16 строк в первом кадре давали рывок в начале анимации. Сами кодировки обычно уже
        // собраны: настройки начинают сборку при открытии
        val isListShown = rememberIsMftlrsPageTransitionFinished()
        val charsets = produceState(ArchiveEncodings.list) { value = ArchiveEncodings.load() }.value
        if (!isListShown || charsets == null) return
        val selected = remember { Settings.ARCHIVE_FILE_NAME_ENCODING.valueCompat }
        val listState = rememberMftlrsPageObject("list") { // переживает переезд панель ↔ диалог
            val index = charsets.indexOfFirst { it.first == selected }
            LazyListState(firstVisibleItemIndex = (index - ROWS_ABOVE_SELECTED).coerceAtLeast(0))
        }

        ArchiveEncodingPageContent(
            charsets = charsets,
            selected = selected,
            listState = listState,
            bottomInset = contentPadding.calculateBottomPadding(),
            onSelect = {
                Settings.ARCHIVE_FILE_NAME_ENCODING.putValue(it)
                back()
            },
        )
    }
}

@Composable
private fun ArchiveEncodingPageContent(
    charsets: List<Pair<String, String>>, // имя для настройки и название для показа
    selected: String,
    listState: LazyListState,
    bottomInset: Dp, // под панель навигации: прокрутка уходит под неё
    onSelect: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = BOTTOM_PADDING + bottomInset),
    ) {
        items(charsets, key = { it.first }) { (name, displayName) ->
            MftlrsRadioRow(text = displayName, isSelected = name == selected, onClick = { onSelect(name) })
        }
    }
}

@PreviewLightDark
@Composable
private fun ArchiveEncodingPagePreview() {
    PagePreview(
        title = stringResource(R.string.settings_archive_file_name_encoding_title),
        isDialog = false,
        hasBack = true,
    ) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            ArchiveEncodingPageContent(
                charsets = listOf("GBK", "ISO-8859-1", "Shift_JIS", "UTF-8", "windows-1251").map { it to it },
                selected = "UTF-8",
                listState = rememberLazyListState(),
                bottomInset = 0.dp,
                onSelect = {},
            )
        }
    }
}
