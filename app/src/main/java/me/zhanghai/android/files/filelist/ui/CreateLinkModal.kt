/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.relativizeSymbolicLinkTarget
import me.zhanghai.android.files.filelist.CreateSymbolicLinksError
import me.zhanghai.android.files.filelist.FileListDialog
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.ui.compose.MFTLRS_DIALOG_WIDTH
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsModal

// «Создать ссылки здесь» с панели «Ссылка на …»: «Абсолютная | Относительная» и строка того, что запишется; при одной
// цели — поле имени, при нескольких — пометка, что имена как у целей. Ссылки создаёт само окно (FileListViewModel):
// пока идёт создание — «Создать» неактивна, ошибка — крупно внутри, окно остаётся. Всегда в композиции,
// dialog == null — скрыто. Имя и переключатель — здесь, вне MftlrsModal: переживают поворот и переезд между панелью
// и окном по центру
@Composable
internal fun FileListCreateLinkModal(
    dialog: FileListDialog.CreateSymbolicLinks?,
    windowInsets: Insets, // px, с клавиатурой: панель растёт над ней
    checkName: (String) -> NameInput,
    onCreate: (name: String?, isRelative: Boolean) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val isWide = LocalConfiguration.current.isPersistentNavigation
    val name = rememberTextFieldState()
    var isRelative by rememberSaveable { mutableStateOf(false) }
    var initializedFor by rememberSaveable { mutableStateOf<Long?>(null) } // новое окно — заново, поворот — нет
    // Уезжает со старым текстом, а не пустым
    val lastShown = remember { arrayOf(dialog) }
    if (dialog != null) lastShown[0] = dialog
    val shownDialog = lastShown[0]

    LaunchedEffect(dialog?.id) {
        if (dialog == null || dialog.id == initializedFor) return@LaunchedEffect
        initializedFor = dialog.id
        name.setTextAndPlaceCursorAtEnd(dialog.targets.first().fileName.toString())
        isRelative = false
    }

    MftlrsModal(
        visible = dialog != null,
        isWide = isWide,
        onDismissRequest = onDismissRequest,
        windowInsets = windowInsets,
        dialogMinWidth = MFTLRS_DIALOG_WIDTH,
        isDialogFullScreen = true, // поле имени
    ) {
        if (shownDialog == null) return@MftlrsModal
        val isSingle = shownDialog.targets.size == 1
        val nameText = name.text.toString().trim()
        val nameInput = if (isSingle) checkName(nameText) else null
        val creation = shownDialog.creation
        val canCreate = (!isSingle || nameInput is NameInput.Valid) && !creation.isCreating
        val create = {
            onCreate(if (isSingle) nameText else null, isRelative)
        }

        MftlrsChoice(
            title = if (isSingle) {
                stringResource(R.string.file_item_action_create_symbolic_link)
            } else {
                stringResource(R.string.file_list_create_links_title_format, shownDialog.targets.size)
            },
            buttons = listOf(
                MftlrsChoiceButton(
                    stringResource(if (creation.error != null) R.string.retry else R.string.file_list_action_create),
                    MftlrsChoiceRole.PRIMARY,
                    if (canCreate) create else null,
                ),
                MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onDismissRequest),
            ),
            buttonsInRow = isWide,
        ) {
            if (isSingle) {
                // Пустое — кнопка неактивна без текста; недопустимое или занятое — текст под полем. Строка под ошибку
                // есть всегда: окно не меняет высоту, пока вводят имя
                val errorRes = (nameInput as? NameInput.Invalid)?.errorRes?.takeIf { nameText.isNotEmpty() }
                OutlinedTextField(
                    state = name,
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
            LinkTargetPreview(shownDialog, isRelative)
            creation.error?.let { CreateLinksErrorText(it) }
        }
    }
}

// «Абсолютная | Относительная» — как записать цель в новую ссылку. Общее с шагом «Ссылка» панели создания
@Composable
internal fun SymbolicLinkKindRow(isRelative: Boolean, onIsRelativeChange: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        listOf(false, true).forEachIndexed { index, relative ->
            SegmentedButton(
                selected = isRelative == relative,
                onClick = { onIsRelativeChange(relative) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
            ) {
                Text(
                    stringResource(
                        if (relative) R.string.file_list_create_link_relative else R.string.file_list_create_link_absolute
                    )
                )
            }
        }
    }
}

// Что запишется в ссылку: «→ /data/…/target.txt» или «→ ../target.txt». Одной строкой, сокращение посередине:
// высота не меняется при переключении «Абсолютная | Относительная». Пустая цель — пустая строка той же высоты
@Composable
internal fun SymbolicLinkTargetLine(targetString: String, modifier: Modifier = Modifier) {
    Text(
        text = if (targetString.isEmpty()) {
            ""
        } else {
            stringResource(R.string.file_item_description_symbolic_link_format, targetString)
        },
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        softWrap = false,
        style = MaterialTheme.typography.bodyMedium,
    )
}

// Строка цели; при нескольких — первая и «и ещё N»
@Composable
private fun LinkTargetPreview(dialog: FileListDialog.CreateSymbolicLinks, isRelative: Boolean) {
    val target = dialog.targets.first()
    SymbolicLinkTargetLine(
        if (isRelative) dialog.directory.relativizeSymbolicLinkTarget(target) else target.toString()
    )
    if (dialog.targets.size > 1) {
        Text(
            text = stringResource(R.string.file_list_create_links_more_format, dialog.targets.size - 1),
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

// Что не вышло — крупно, цветом ошибки; ниже мелко причина от системы
@Composable
internal fun CreateLinksErrorText(error: CreateSymbolicLinksError) {
    val message = when {
        error.failedNames.isEmpty() -> stringResource(R.string.file_list_create_link_timeout)
        error.totalCount == 1 -> stringResource(R.string.file_list_create_link_error)
        else -> stringResource(
            R.string.file_list_create_links_error_format, error.failedNames.size, error.totalCount,
            error.failedNames.joinToString(", "),
        )
    }
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
    )
    error.reason?.let {
        Text(
            text = it,
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}