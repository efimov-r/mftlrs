/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Encodings
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// Вопросы перед записью с потерями. request — что сохраняли: «Отмена» ведёт назад — к тексту, списку кодировок или
// вопросу при выходе

private const val MAX_SHOWN_CHARACTERS = 10

// Часть файла не прочиталась в выбранной кодировке: в тексте вместо неё «�»
@Parcelize
internal data class BadBytesPage(
    private val request: SaveRequest,
    private val encodingName: String,
) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.text_editor_bad_bytes_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val editorActions = LocalTextEditorActions.current

        SaveLossPageContent(
            text = stringResource(R.string.text_editor_bad_bytes_message_format, encodingLabel(encodingName)),
            button = MftlrsChoiceButton(
                stringResource(R.string.text_editor_save_anyway),
                MftlrsChoiceRole.DESTRUCTIVE,
                { editorActions.onSave(request.copy(areBadBytesAccepted = true)) },
            ),
            buttonsInRow = isWide,
            onCancel = { back() },
        )
    }
}

// В тексте есть знаки, которых в кодировке нет. characters — они, через пробел (missingCharactersText)
@Parcelize
internal data class MissingCharactersPage(
    private val request: SaveRequest,
    private val encodingName: String,
    private val characters: String,
) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.text_editor_save_in_utf8_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val editorActions = LocalTextEditorActions.current

        SaveLossPageContent(
            text = stringResource(
                R.string.text_editor_missing_characters_message_format, encodingLabel(encodingName), characters,
            ).replace("….", "…"), // показаны не все знаки: точка после многоточия не нужна
            button = MftlrsChoiceButton(
                stringResource(R.string.text_editor_save_in_utf8),
                MftlrsChoiceRole.PRIMARY,
                { editorActions.onSave(request.copy(encodingName = Charsets.UTF_8.name())) },
            ),
            buttonsInRow = isWide,
            onCancel = { back() },
        )
    }
}

internal fun missingCharactersText(characters: List<String>): String =
    characters.take(MAX_SHOWN_CHARACTERS).joinToString(" ") + if (characters.size > MAX_SHOWN_CHARACTERS) " …" else ""

@Composable
private fun encodingLabel(name: String): String {
    val context = LocalContext.current
    return remember(name) { Encodings.label(name, context) }
}

@Composable
private fun SaveLossPageContent(
    text: String,
    button: MftlrsChoiceButton,
    buttonsInRow: Boolean,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            button,
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}

@PreviewLightDark
@Composable
private fun BadBytesPagePreview() {
    PagePreview(
        title = stringResource(R.string.text_editor_bad_bytes_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        SaveLossPageContent(
            text = stringResource(R.string.text_editor_bad_bytes_message_format, "UTF-8"),
            button = MftlrsChoiceButton(
                stringResource(R.string.text_editor_save_anyway), MftlrsChoiceRole.DESTRUCTIVE, {},
            ),
            buttonsInRow = false,
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun MissingCharactersPagePreview() {
    PagePreview(
        title = stringResource(R.string.text_editor_save_in_utf8_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        SaveLossPageContent(
            text = stringResource(
                R.string.text_editor_missing_characters_message_format, "Кириллица, Windows (CP1251)", "😀 ü",
            ),
            button = MftlrsChoiceButton(
                stringResource(R.string.text_editor_save_in_utf8), MftlrsChoiceRole.PRIMARY, {},
            ),
            buttonsInRow = false,
            onCancel = {},
        )
    }
}
