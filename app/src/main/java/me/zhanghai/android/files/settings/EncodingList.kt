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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsGroupHeader
import me.zhanghai.android.files.ui.compose.MftlrsRadioRow
import me.zhanghai.android.files.ui.compose.MftlrsSectionHeader
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberIsMftlrsPageTransitionFinished
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState

private val BOTTOM_PADDING = 8.dp
private const val ROWS_ABOVE_SELECTED = 2 // при открытии выбранная — не у самого края
private const val ROWS_SEEN_AT_TOP = 6 // выбранную среди первых видно и без прокрутки, над ней — «По умолчанию»

// Строка над кодировками: «Авто» в настройках, «По умолчанию» у архива. name — что выбирается вместо имени кодировки
internal class EncodingOption(val name: String, val text: String, val supportingText: String)

// Содержимое страницы выбора кодировки (FULL): сверху option, «Частые» с пояснениями, ниже свёрнуты «Все кодировки»
// Java по имени. Список открыт на выбранной; она не из частых — «Все» раскрыты сразу. Кодировка имён в архивах
// (ArchiveEncodingPage), одного архива (ArchiveNameEncodingPage) и FTP-сервера (FtpEncodingPage); isForText — самого
// текста (TextEncodingPage), с UTF-16 и UTF-32: имён файлов в них не бывает. example — что получится в этой кодировке,
// второй строкой. onSelect: true — выбрана, отметка сразу на нажатой: страница уходит назад уже с ней
@Composable
internal fun MftlrsPageScope.EncodingList(
    selected: String,
    option: EncodingOption? = null,
    isForText: Boolean = false,
    example: ((String) -> String)? = null,
    onSelect: (String) -> Boolean,
) {
    var shownSelected by remember { mutableStateOf(selected) }
    // Список — после сдвига: ~16 строк в первом кадре давали рывок в начале анимации. Сами кодировки обычно уже
    // собраны: настройки начинают сборку при открытии
    val isListShown = rememberIsMftlrsPageTransitionFinished()
    val charsets = produceState(if (isForText) Encodings.list else Encodings.fileNameList) {
        value = if (isForText) Encodings.load() else Encodings.loadForFileNames()
    }.value
    if (!isListShown || charsets == null) return
    val context = LocalContext.current
    val frequent = remember(charsets) {
        Encodings.frequentEncodings
            .filter { name -> charsets.any { it.first == name } }
            .map { it to Encodings.label(it, context) }
    }
    val selectedFrequentIndex = frequent.indexOfFirst { it.first == selected }
    // -1 — option или отмечать нечего: у сервера осталась UTF-16
    val selectedIndex = if (selectedFrequentIndex != -1) -1 else charsets.indexOfFirst { it.first == selected }
    var isAllExpanded by rememberMftlrsPageState("allExpanded") { selectedIndex != -1 }
    val listState = rememberMftlrsPageObject("list") { // переживает переезд панель ↔ диалог
        val firstFrequentRow = (if (option != null) 1 else 0) + 1 // строка option, заголовок частых
        val row = when {
            selectedFrequentIndex != -1 -> firstFrequentRow + selectedFrequentIndex
            selectedIndex != -1 -> firstFrequentRow + frequent.size + 1 + selectedIndex // и заголовок всех
            else -> 0
        }
        LazyListState(firstVisibleItemIndex = if (row < ROWS_SEEN_AT_TOP) 0 else row - ROWS_ABOVE_SELECTED)
    }

    EncodingListContent(
        option = option,
        frequent = frequent,
        charsets = charsets,
        example = example,
        selected = shownSelected,
        isAllExpanded = isAllExpanded,
        listState = listState,
        bottomInset = contentPadding.calculateBottomPadding(),
        onAllExpandedChange = { isAllExpanded = it },
        onSelect = { if (onSelect(it)) shownSelected = it },
    )
}

@Composable
private fun EncodingListContent(
    option: EncodingOption?,
    frequent: List<Pair<String, String>>, // имя и название для показа
    charsets: List<Pair<String, String>>,
    example: ((String) -> String)?,
    selected: String,
    isAllExpanded: Boolean,
    listState: LazyListState,
    bottomInset: Dp, // под панель навигации: прокрутка уходит под неё
    onAllExpandedChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = BOTTOM_PADDING + bottomInset),
    ) {
        if (option != null) {
            item(key = "option") {
                MftlrsRadioRow(
                    text = option.text,
                    isSelected = option.name == selected,
                    onClick = { onSelect(option.name) },
                    supportingText = option.supportingText,
                )
            }
        }
        item(key = "frequentHeader") {
            MftlrsGroupHeader(title = stringResource(R.string.encoding_list_frequent), hasDivider = option != null)
        }
        items(frequent, key = { "frequent/${it.first}" }) { (name, label) ->
            EncodingRow(name, label, example, name == selected, onSelect)
        }
        item(key = "allHeader") {
            MftlrsSectionHeader(stringResource(R.string.encoding_list_all), isAllExpanded, onAllExpandedChange)
        }
        if (isAllExpanded) {
            items(charsets, key = { it.first }) { (name, displayName) ->
                EncodingRow(name, displayName, example, name == selected, onSelect)
            }
        }
    }
}

@Composable
private fun EncodingRow(
    name: String,
    text: String,
    example: ((String) -> String)?,
    isSelected: Boolean,
    onSelect: (String) -> Unit,
) {
    MftlrsRadioRow(
        text = text,
        isSelected = isSelected,
        onClick = { onSelect(name) },
        supportingText = remember(name, example) { example?.invoke(name) },
        supportingMaxLines = 1,
    )
}

@PreviewLightDark
@Composable
private fun EncodingListPreview() {
    PagePreview(
        title = stringResource(R.string.archive_name_encoding_title),
        isDialog = false,
    ) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            EncodingListContent(
                option = EncodingOption(
                    name = "",
                    text = stringResource(R.string.archive_name_encoding_default),
                    supportingText = "Авто: Кириллица, DOS (CP866)\nОтчёт.docx, Море.jpg",
                ),
                frequent = listOf(
                    "UTF-8" to "UTF-8",
                    "IBM866" to "Кириллица, DOS (CP866)",
                    "windows-1251" to "Кириллица, Windows (CP1251)",
                ),
                charsets = listOf("Big5", "GBK", "ISO-8859-1", "Shift_JIS", "UTF-8", "windows-1251").map { it to it },
                example = { if (it == "IBM866") "Отчёт.docx, Море.jpg" else "Žв稥.docx, ЊaҐ.jpg" },
                selected = "",
                isAllExpanded = false,
                listState = rememberLazyListState(),
                bottomInset = 0.dp,
                onAllExpandedChange = {},
                onSelect = {},
            )
        }
    }
}
