/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.relativizeSymbolicLinkTarget
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.filelist.SymbolicLinkCreationViewModel
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.ParcelableParceler

// «Создать ссылки здесь» с панели «Ссылки: N»: ссылки в directory на цели из буфера (их targetCount, сами цели — из
// FileListViewModel: список в Parcel не кладём). «Абсолютная | Относительная» и строка того, что запишется; при одной
// цели — поле имени, при нескольких — пометка, что имена как у целей. Ссылки создаёт само окно: пока идёт создание —
// «Создать» неактивна, ошибка — крупно внутри, окно остаётся, «Повторить» — только несозданные. Созданы — буфер
// очищается, окно закрывается
@Parcelize
internal data class CreateLinksPage(
    val directory: @WriteWith<ParcelableParceler> Path,
    val targetCount: Int,
) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String =
        if (targetCount == 1) {
            stringResource(R.string.file_item_action_create_symbolic_link)
        } else {
            stringResource(R.string.file_list_create_links_title_format, targetCount)
        }

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val viewModel = viewModel { SymbolicLinkCreationViewModel() }
        val creation by viewModel.creation.collectAsState()
        val initialTargets = rememberMftlrsPageObject("targets") { screen.pasteState.files.map { it.path } }
        val targets = creation.retryTargets ?: initialTargets
        val isSingle = initialTargets.size == 1
        val nameField = rememberMftlrsPageTextFieldState(
            "name", initialTargets.firstOrNull()?.fileName?.toString().orEmpty(),
        )
        var isRelative by rememberMftlrsPageState("isRelative") { false }

        LaunchedEffect(creation.isCreated) {
            if (!creation.isCreated) return@LaunchedEffect
            screen.clearPasteState()
            close()
        }

        val nameText = nameField.text.toString().trim()
        val nameInput = if (isSingle) screen.checkSymbolicLinkName(nameText) else null
        val canCreate = targets.isNotEmpty() && (!isSingle || nameInput is NameInput.Valid) && !creation.isCreating
        val create = { viewModel.create(targets, directory, if (isSingle) nameText else null, isRelative) }

        MftlrsChoice(
            buttons = listOf(
                MftlrsChoiceButton(
                    stringResource(if (creation.error != null) R.string.retry else R.string.file_list_action_create),
                    MftlrsChoiceRole.PRIMARY,
                    if (canCreate) create else null,
                ),
                MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL) { close() },
            ),
            buttonsInRow = isWide,
        ) {
            if (isSingle) {
                // Пустое — кнопка неактивна без текста; недопустимое или занятое — текст под полем. Строка под ошибку
                // есть всегда: окно не меняет высоту, пока вводят имя
                val errorRes = (nameInput as? NameInput.Invalid)?.errorRes?.takeIf { nameText.isNotEmpty() }
                OutlinedTextField(
                    state = nameField,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.file_list_create_link_name)) },
                    isError = errorRes != null,
                    supportingText = { Text(errorRes?.let { stringResource(it) }.orEmpty()) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
            } else {
                Text(
                    text = stringResource(R.string.file_list_create_links_names_note),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SymbolicLinkKindRow(isRelative = isRelative, onIsRelativeChange = { isRelative = it })
            if (targets.isNotEmpty()) LinkTargetPreview(directory, targets, isRelative)
            creation.error?.let { CreateLinksErrorText(it) }
        }
    }
}

// Строка цели; при нескольких — первая и «и ещё N»
@Composable
private fun LinkTargetPreview(directory: Path, targets: List<Path>, isRelative: Boolean) {
    val target = targets.first()
    SymbolicLinkTargetLine(if (isRelative) directory.relativizeSymbolicLinkTarget(target) else target.toString())
    if (targets.size > 1) {
        Text(
            text = stringResource(R.string.file_list_create_links_more_format, targets.size - 1),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
