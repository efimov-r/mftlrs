/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.EncodingList
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.util.Loading
import java.nio.charset.Charset

// «Кодировка…» — в какой читать файл: у каждой — его строка в ней. isForSaving — «Сохранить в другой кодировке…»: без
// строк, текст в поле уже прочитан; не всё в ней запишется — вопрос поверх списка (MissingCharactersPage)
@Parcelize
internal data class TextEncodingPage(private val isForSaving: Boolean) : MftlrsPage {
    @Composable
    override fun title(): String =
        stringResource(if (isForSaving) R.string.text_editor_save_encoding_title else R.string.text_editor_encoding)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val editorActions = LocalTextEditorActions.current
        val selected = editorActions.encodingName.orEmpty()

        if (isForSaving) {
            EncodingList(selected = selected, isForText = true) { editorActions.onSave(SaveRequest(encodingName = it)) }
            return
        }

        val loaded = rememberMftlrsLoad("sample", Unit) { editorActions.readSample() }
        if (loaded == null || loaded is Loading) return
        val sample = loaded.value
        val example = remember(sample) {
            if (sample == null) null else { name: String -> sample.decode(Charset.forName(name)) }
        }
        EncodingList(selected = selected, isForText = true, example = example) {
            editorActions.onEncodingChoose(it)
            true
        }
    }
}
