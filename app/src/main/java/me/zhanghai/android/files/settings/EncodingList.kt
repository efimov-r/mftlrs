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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsGroupHeader
import me.zhanghai.android.files.ui.compose.MftlrsRadioRow
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberIsMftlrsPageTransitionFinished
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject

private val BOTTOM_PADDING = 8.dp
private const val ROWS_ABOVE_SELECTED = 2 // при открытии выбранная — не у самого края

// Частые кодировки имён файлов: Юникод, кириллица, китайский, японский, западноевропейская
private val FREQUENT_ENCODINGS = listOf("UTF-8", "windows-1251", "GBK", "Shift_JIS", "ISO-8859-1", "KOI8-R")

// Содержимое страницы выбора кодировки (FULL): сверху «Частые», ниже «Все кодировки» Java по имени; выбранная из
// частых — открыт сверху, иначе — у выбранной во всех. Кодировка имён в архивах (ArchiveEncodingPage) и кодировка
// FTP-сервера (storage/FtpEncodingPage). Выбор — отметка сразу на нажатой: страница уходит назад уже с ней
@Composable
internal fun MftlrsPageScope.EncodingList(selected: String, onSelect: (String) -> Unit) {
    var shownSelected by remember { mutableStateOf(selected) }
    // Список — после сдвига: ~16 строк в первом кадре давали рывок в начале анимации. Сами кодировки обычно уже
    // собраны: настройки начинают сборку при открытии
    val isListShown = rememberIsMftlrsPageTransitionFinished()
    val charsets = produceState(Encodings.list) { value = Encodings.load() }.value
    if (!isListShown || charsets == null) return
    val frequent = FREQUENT_ENCODINGS.mapNotNull { name -> charsets.find { it.first == name } }
    val listState = rememberMftlrsPageObject("list") { // переживает переезд панель ↔ диалог
        val index = if (frequent.any { it.first == selected }) {
            0
        } else {
            // заголовок частых, частые, заголовок всех
            frequent.size + 2 + charsets.indexOfFirst { it.first == selected } - ROWS_ABOVE_SELECTED
        }
        LazyListState(firstVisibleItemIndex = index.coerceAtLeast(0))
    }

    EncodingListContent(
        frequent = frequent,
        charsets = charsets,
        selected = shownSelected,
        listState = listState,
        bottomInset = contentPadding.calculateBottomPadding(),
        onSelect = {
            shownSelected = it
            onSelect(it)
        },
    )
}

@Composable
private fun EncodingListContent(
    frequent: List<Pair<String, String>>, // имя и название для показа
    charsets: List<Pair<String, String>>,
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
        item(key = "frequentHeader") {
            MftlrsGroupHeader(title = stringResource(R.string.encoding_list_frequent), hasDivider = false)
        }
        items(frequent, key = { "frequent/${it.first}" }) { (name, displayName) ->
            MftlrsRadioRow(text = displayName, isSelected = name == selected, onClick = { onSelect(name) })
        }
        item(key = "allHeader") { MftlrsGroupHeader(title = stringResource(R.string.encoding_list_all)) }
        items(charsets, key = { it.first }) { (name, displayName) ->
            MftlrsRadioRow(text = displayName, isSelected = name == selected, onClick = { onSelect(name) })
        }
    }
}

@PreviewLightDark
@Composable
private fun EncodingListPreview() {
    PagePreview(
        title = stringResource(R.string.settings_archive_file_name_encoding_title),
        isDialog = false,
        hasBack = true,
    ) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            EncodingListContent(
                frequent = listOf("UTF-8", "windows-1251", "GBK").map { it to it },
                charsets = listOf("Big5", "GBK", "ISO-8859-1", "Shift_JIS", "UTF-8", "windows-1251").map { it to it },
                selected = "UTF-8",
                listState = rememberLazyListState(),
                bottomInset = 0.dp,
                onSelect = {},
            )
        }
    }
}
