/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.os.Parcelable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.parcelize.Parcelize

// Что страницы редактора делают с ним — даёт TextEditorFragment: текст — в его поле
@Immutable
internal data class TextEditorActions(
    val isFileMaybeBroken: Boolean, // прошлая запись оборвалась
    val encodingName: String?, // кодировка текста в поле; null — ещё не выбрана
    val readSample: suspend () -> EncodingSample?,
    val onEncodingChoose: (name: String) -> Unit, // прочитать файл в ней
    val onSave: (SaveRequest) -> Boolean, // false — сначала вопрос о потерях, он уже открыт
    val onDiscard: () -> Unit,
)

internal val LocalTextEditorActions = staticCompositionLocalOf<TextEditorActions> {
    error("LocalTextEditorActions не задан: страница вне редактора")
}

// Как сохранить: с ним идёт и вопрос о потерях, чтобы после ответа закончить начатое
@Parcelize
internal data class SaveRequest(
    val encodingName: String? = null, // другая кодировка; null — та, что у текста
    val isClosing: Boolean = false, // закрыть редактор, когда запишется
    val areBadBytesAccepted: Boolean = false, // «Всё равно сохранить»
) : Parcelable
