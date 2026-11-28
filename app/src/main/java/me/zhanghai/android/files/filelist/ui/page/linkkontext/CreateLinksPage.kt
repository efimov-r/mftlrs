/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.linkkontext

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.relativizeSymbolicLinkTarget
import me.zhanghai.android.files.filelist.CreateSymbolicLinksError
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.filelist.SymbolicLinkCreationViewModel
import me.zhanghai.android.files.filelist.ui.CreateLinksErrorText
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.filelist.ui.SymbolicLinkKindRow
import me.zhanghai.android.files.filelist.ui.SymbolicLinkTargetLine
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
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
        // Пустое — кнопка неактивна без текста; недопустимое или занятое — текст под полем
        val nameErrorRes = (nameInput as? NameInput.Invalid)?.errorRes?.takeIf { nameText.isNotEmpty() }
        val firstTarget = targets.firstOrNull()?.let {
            if (isRelative) directory.relativizeSymbolicLinkTarget(it) else it.toString()
        }

        CreateLinksPageContent(
            nameField = if (isSingle) nameField else null,
            nameErrorRes = nameErrorRes,
            isRelative = isRelative,
            onIsRelativeChange = { isRelative = it },
            firstTarget = firstTarget,
            moreTargetCount = (targets.size - 1).coerceAtLeast(0),
            error = creation.error,
            buttonsInRow = isWide,
            onCreate = if (canCreate) create else null,
            onCancel = { close() },
        )
    }
}

@Composable
private fun CreateLinksPageContent(
    nameField: TextFieldState?, // null — несколько целей, имена как у них
    @StringRes nameErrorRes: Int?,
    isRelative: Boolean,
    onIsRelativeChange: (Boolean) -> Unit,
    firstTarget: String?, // что запишется в первую ссылку; null — целей нет
    moreTargetCount: Int,
    error: CreateSymbolicLinksError?,
    buttonsInRow: Boolean,
    onCreate: (() -> Unit)?, // null — «Создать» неактивна
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(
                stringResource(if (error != null) R.string.retry else R.string.file_list_action_create),
                MftlrsChoiceRole.PRIMARY,
                onCreate,
            ),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        if (nameField != null) {
            // Строка под ошибку есть всегда: окно не меняет высоту, пока вводят имя
            OutlinedTextField(
                state = nameField,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.file_list_create_link_name)) },
                isError = nameErrorRes != null,
                supportingText = { Text(nameErrorRes?.let { stringResource(it) }.orEmpty()) },
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        } else {
            Text(
                text = stringResource(R.string.file_list_create_links_names_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SymbolicLinkKindRow(isRelative = isRelative, onIsRelativeChange = onIsRelativeChange)
        firstTarget?.let { LinkTargetLines(it, moreTargetCount) }
        error?.let { CreateLinksErrorText(it) }
    }
}

// Строка цели; при нескольких — первая и «и ещё N»
@Composable
private fun LinkTargetLines(firstTarget: String, moreCount: Int) {
    SymbolicLinkTargetLine(firstTarget)
    if (moreCount > 0) {
        Text(
            text = stringResource(R.string.file_list_create_links_more_format, moreCount),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateLinksPageSinglePreview() {
    PagePreview(
        title = stringResource(R.string.file_item_action_create_symbolic_link),
        isDialog = false,
        hasCancel = true,
    ) {
        CreateLinksPageContent(
            nameField = rememberTextFieldState("target.txt"),
            nameErrorRes = null,
            isRelative = false,
            onIsRelativeChange = {},
            firstTarget = "/data/local/tmp/notes/target.txt",
            moreTargetCount = 0,
            error = null,
            buttonsInRow = false,
            onCreate = {},
            onCancel = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateLinksPageMultiplePreview() {
    PagePreview(
        title = stringResource(R.string.file_list_create_links_title_format, 3),
        isDialog = true,
        hasCancel = true,
    ) {
        CreateLinksPageContent(
            nameField = null,
            nameErrorRes = null,
            isRelative = true,
            onIsRelativeChange = {},
            firstTarget = "../notes/target.txt",
            moreTargetCount = 2,
            error = null,
            buttonsInRow = true,
            onCreate = {},
            onCancel = {},
        )
    }
}

// Часть ссылок не создана: «Повторить» — только несозданные
@PreviewLightDark
@Composable
private fun CreateLinksPageErrorPreview() {
    PagePreview(
        title = stringResource(R.string.file_list_create_links_title_format, 3),
        isDialog = false,
        hasCancel = true,
    ) {
        CreateLinksPageContent(
            nameField = null,
            nameErrorRes = null,
            isRelative = false,
            onIsRelativeChange = {},
            firstTarget = "/data/local/tmp/notes/photo.jpg",
            moreTargetCount = 1,
            error = CreateSymbolicLinksError(
                failedNames = listOf("photo.jpg", "video.mp4"),
                totalCount = 3,
                reason = "/storage/emulated/0/photo.jpg: Permission denied",
            ),
            buttonsInRow = false,
            onCreate = {},
            onCancel = {},
        )
    }
}
