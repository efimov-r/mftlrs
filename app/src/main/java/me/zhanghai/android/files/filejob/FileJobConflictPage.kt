/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Context
import android.os.Parcelable
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.baseName
import me.zhanghai.android.files.file.fileSize
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.lastModifiedInstant
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.filelist.checkFileName
import me.zhanghai.android.files.filelist.ui.FileItemIcon
import me.zhanghai.android.files.ui.compose.MftlrsCard
import me.zhanghai.android.files.ui.compose.MftlrsCheckboxRow
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsExpandableContent
import me.zhanghai.android.files.ui.compose.MftlrsIconToggleButton
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsPageFocus
import me.zhanghai.android.files.ui.page.rememberMftlrsPageFocus
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import kotlin.math.abs

private const val NAME_FOCUS_KEY = "name"

private const val SAME_TIME_MILLIS = 2000L // точность времени на FAT и в ZIP

private val WIDE_DIALOG_WIDTH = 640.dp // две карточки рядом: в обычные 560 дата с размером не влезает

internal class FileJobConflictAnswer(
    val action: FileJobConflictAction,
    val name: String? = null, // новое имя, у RENAME
    val isAll: Boolean = false, // и остальным файлам (папкам)
)

@Parcelize
internal data class FileJobConflictQuestion(
    val sourceFile: FileItem,
    val targetFile: FileItem,
    val type: CopyMoveType,
    val canApplyToAll: Boolean, // файл не последний: дальше могут быть ещё совпадения
) : Parcelable {
    val isTargetDirectory: Boolean
        get() = targetFile.attributesNoFollowLinks.isDirectory

    // Папка на папку — содержимое объединяется, остальное заменяется
    val isMerge: Boolean
        get() = sourceFile.attributesNoFollowLinks.isDirectory && isTargetDirectory

    // Файл на папку — нет: папка со всем содержимым пропала бы ради файла. Остаётся новое имя или пропустить
    val canMergeOrReplace: Boolean
        get() = isMerge || !isTargetDirectory
}

// Файл или папка с таким именем уже есть. Файл — две карточки: «Копируется» («Переносится», «Извлекается»; «Новый»
// путался с пометкой) и «Уже в папке», у более свежего — «новее»; папка — одна. Карандаш открывает поле имени в первой
// карточке, главная кнопка становится «Переименовать» (вариант «а» владельца: четвёртой кнопки нет). Флажок —
// отдельно для файлов и папок, как его понимает операция (ActionAllInfo); к новому имени не относится. Файл на папку —
// без «Заменить»: главная кнопка сразу «Переименовать» и открывает поле, как карандаш
@Parcelize
internal data class FileJobConflictPage(
    val question: FileJobConflictQuestion,
) : FileJobQuestionPage<FileJobConflictAnswer> {
    override val dismissAnswer: FileJobConflictAnswer
        get() = FileJobConflictAnswer(FileJobConflictAction.SKIP) // только этот файл

    override val dialogWidth: Dp
        get() = WIDE_DIALOG_WIDTH

    @Composable
    override fun title(): String = stringResource(conflictTitleRes(question.isTargetDirectory))

    @Composable
    override fun MftlrsPageScope.Content() {
        val onAnswer = rememberAnswer()
        val focusManager = LocalFocusManager.current
        val targetFile = question.targetFile
        var isAll by rememberMftlrsPageState("isAll") { false }
        var isRenaming by rememberMftlrsPageState("isRenaming") { false }
        val nameState =
            rememberMftlrsPageTextFieldState("name", targetFile.name, TextRange(0, targetFile.baseName.length))
        val focus = rememberMftlrsPageFocus(null)
        // Занято ли новое имя, проверит сама операция — и спросит снова
        val nameInput = checkFileName(nameState.text.toString().trim(), targetFile.name) { false }
        val newName = (nameInput as? NameInput.Valid)?.name

        LaunchedEffect(isRenaming) {
            if (isRenaming) focus.moveTo(NAME_FOCUS_KEY)
        }

        val changeRenaming = { isOpen: Boolean ->
            isRenaming = isOpen
            if (!isOpen) focusManager.clearFocus() // клавиатура уходит вместе с полем
        }
        // «Назад» сначала закрывает поле имени, потом — пропуск файла. Уходящее окно не перестраивается
        BackHandler(enabled = isRenaming) { if (isOnTop) changeRenaming(false) }

        val answer = { action: FileJobConflictAction, name: String? ->
            onAnswer(FileJobConflictAnswer(action, name, question.canApplyToAll && isAll && !isRenaming))
            close()
        }
        val rename = newName?.let { { answer(FileJobConflictAction.RENAME, it) } }

        FileJobConflictPageContent(
            name = targetFile.name,
            files = rememberConflictFiles(question),
            canMergeOrReplace = question.canMergeOrReplace,
            canApplyToAll = question.canApplyToAll,
            isAll = isAll,
            isWide = isWide,
            rename = ConflictRename(
                isOpen = isRenaming,
                state = nameState,
                errorRes = (nameInput as? NameInput.Invalid)?.errorRes,
                fieldModifier = Modifier.mftlrsPageFocus(focus, NAME_FOCUS_KEY),
                onOpenChange = changeRenaming,
                onConfirm = rename,
            ),
            onAllChange = { isAll = it },
            onAnswer = { answer(it, null) },
        )
    }
}

// Кто новее: true — тот, что копируется, false — тот, что в папке, null — времени одного из них нет или оно одно и то же
internal fun isSourceNewer(sourceMillis: Long, targetMillis: Long): Boolean? =
    when {
        sourceMillis <= 0 || targetMillis <= 0 -> null
        abs(sourceMillis - targetMillis) <= SAME_TIME_MILLIS -> null
        else -> sourceMillis > targetMillis
    }

@StringRes
private fun conflictTitleRes(isTargetDirectory: Boolean): Int =
    if (isTargetDirectory) R.string.file_job_conflict_title_folder else R.string.file_job_conflict_title_file

// Что показать в карточках; без FileItem, чтобы превью строились без файловой системы
private sealed interface ConflictFiles {
    class Merge(val folder: ConflictFile) : ConflictFiles

    class Replace(
        @StringRes val sourceLabelRes: Int, // «Копируется», «Извлекается» или «Переносится»
        val source: ConflictFile,
        val target: ConflictFile,
    ) : ConflictFiles
}

private class ConflictFile(
    val details: String?, // дата и размер, у папки при слиянии — где она
    val isNewer: Boolean = false,
    val icon: @Composable () -> Unit, // 48 dp
)

private class ConflictRename(
    val isOpen: Boolean,
    val state: TextFieldState,
    @StringRes val errorRes: Int?,
    val fieldModifier: Modifier = Modifier,
    val onOpenChange: (Boolean) -> Unit,
    val onConfirm: (() -> Unit)?, // null — имя прежнее или не подходит
)

@Composable
private fun rememberConflictFiles(question: FileJobConflictQuestion): ConflictFiles {
    val context = LocalContext.current
    val sourceFile = question.sourceFile
    val targetFile = question.targetFile
    if (question.isMerge) {
        val directory = targetFile.path.parent.toUserFriendlyString()
        return ConflictFiles.Merge(
            ConflictFile(stringResource(R.string.file_job_error_target_format, directory)) { FileItemIcon(targetFile) }
        )
    }
    return remember(question, context) {
        val isSourceNewer = if (sourceFile.attributes.isDirectory || targetFile.attributes.isDirectory) {
            null
        } else {
            isSourceNewer(
                sourceFile.attributes.lastModifiedInstant.toEpochMilli(),
                targetFile.attributes.lastModifiedInstant.toEpochMilli(),
            )
        }
        ConflictFiles.Replace(
            sourceLabelRes = question.type.getResourceId(
                R.string.file_job_conflict_copying,
                R.string.file_job_conflict_extracting,
                R.string.file_job_conflict_moving,
            ),
            source = ConflictFile(sourceFile.getDetails(context), isSourceNewer == true) { FileItemIcon(sourceFile) },
            target = ConflictFile(targetFile.getDetails(context), isSourceNewer == false) { FileItemIcon(targetFile) },
        )
    }
}

// «24 дек. · 1,2 МБ»; времени нет (0 — 1970 год: так бывает в архивах и на серверах) — только размер; у папки ничего
private fun FileItem.getDetails(context: Context): String? {
    if (attributes.isDirectory) return null
    val time = attributes.lastModifiedInstant.takeIf { it.toEpochMilli() > 0 }?.formatShort(context)
    return listOfNotNull(time, attributes.fileSize.formatHumanReadable(context)).joinToString(" · ")
}

@Composable
private fun FileJobConflictPageContent(
    name: String,
    files: ConflictFiles,
    canMergeOrReplace: Boolean,
    canApplyToAll: Boolean,
    isAll: Boolean,
    isWide: Boolean, // карточки рядом, кнопки в ряд
    rename: ConflictRename,
    onAllChange: (Boolean) -> Unit,
    onAnswer: (FileJobConflictAction) -> Unit,
) {
    val isMerge = files is ConflictFiles.Merge
    val confirmText = stringResource(if (isMerge) R.string.merge else R.string.replace)
    val renameText = stringResource(R.string.rename)
    val buttons = listOf(
        MftlrsChoiceButton(
            text = if (rename.isOpen || !canMergeOrReplace) renameText else confirmText,
            role = MftlrsChoiceRole.PRIMARY,
            onClick = when {
                rename.isOpen -> rename.onConfirm
                canMergeOrReplace -> ({ onAnswer(FileJobConflictAction.MERGE_OR_REPLACE) })
                else -> ({ rename.onOpenChange(true) })
            },
            otherTexts = when {
                !canMergeOrReplace -> emptyList()
                rename.isOpen -> listOf(confirmText)
                else -> listOf(renameText)
            },
        ),
        MftlrsChoiceButton(
            stringResource(R.string.skip), MftlrsChoiceRole.SECONDARY, { onAnswer(FileJobConflictAction.SKIP) }
        ),
        MftlrsChoiceButton(
            stringResource(R.string.file_job_error_stop), MftlrsChoiceRole.CANCEL,
            { onAnswer(FileJobConflictAction.STOP) }
        ),
    )

    MftlrsChoice(buttons = buttons, buttonsInRow = isWide, isCancelApart = true) {
        when (files) {
            is ConflictFiles.Merge -> Column { // своя: промежуток до текста уходит вместе с ним
                FileCard(name = name, file = files.folder, rename = rename)
                MftlrsExpandableContent(!rename.isOpen) { // под новым именем папка ни с чем не объединится
                    Text(
                        text = stringResource(R.string.file_job_conflict_merge_message),
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            is ConflictFiles.Replace -> {
                val sourceLabel = stringResource(files.sourceLabelRes)
                val targetLabel = stringResource(R.string.file_job_conflict_existing)
                if (isWide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FileCard(name, files.source, Modifier.weight(1f), sourceLabel, rename)
                        FileCard(name, files.target, Modifier.weight(1f), targetLabel)
                    }
                } else {
                    FileCard(name, files.source, label = sourceLabel, rename = rename)
                    FileCard(name, files.target, label = targetLabel)
                }
            }
        }
        if (canApplyToAll) {
            MftlrsCheckboxRow(
                text = stringResource(
                    if (isMerge) R.string.file_job_conflict_all_folders else R.string.file_job_conflict_all_files
                ),
                isChecked = isAll && !rename.isOpen,
                isEnabled = !rename.isOpen,
                horizontalPadding = 0.dp,
                onCheckedChange = onAllChange,
            )
        }
    }
}

// label — «Копируется» или «Уже в папке», у папки при слиянии нет; rename — карандаш и поле имени под строкой, null — без них
@Composable
private fun FileCard(
    name: String,
    file: ConflictFile,
    modifier: Modifier = Modifier,
    label: String? = null,
    rename: ConflictRename? = null,
) {
    MftlrsCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            file.icon()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                if (label != null) FileCardLabel(text = label, isNewer = file.isNewer)
                Text(
                    text = name,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (file.details != null) {
                    Text(
                        text = file.details,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Без надписи — папка с путём: он режется посередине, дата с размером переносится
                        maxLines = if (label == null) 1 else 2,
                        overflow = if (label == null) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (rename != null) RenameButton(isChecked = rename.isOpen, onCheckedChange = rename.onOpenChange)
        }
        if (rename != null) {
            MftlrsExpandableContent(rename.isOpen) {
                MftlrsTextField(
                    state = rename.state,
                    modifier = rename.fieldModifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                    label = stringResource(R.string.file_job_conflict_name_hint),
                    supportingText = rename.errorRes?.let { stringResource(it) }.orEmpty(), // место под ошибку
                    isError = rename.errorRes != null,
                    imeAction = ImeAction.Done,
                    onImeAction = { rename.onConfirm?.invoke() },
                )
            }
        }
    }
}

@Composable
private fun FileCardLabel(text: String, isNewer: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f, fill = false),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
        )
        if (isNewer) {
            Text(
                text = stringResource(R.string.file_job_conflict_newer),
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.extraSmall)
                    .padding(horizontal = 6.dp),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun RenameButton(isChecked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    MftlrsIconToggleButton(
        checked = isChecked,
        onCheckedChange = onCheckedChange,
        label = stringResource(R.string.rename),
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = Color.Transparent,
            checkedContentColor = MaterialTheme.colorScheme.primary,
        ),
    ) {
        Icon(painter = painterResource(R.drawable.edit_icon_control_normal_24dp), contentDescription = null)
    }
}

private val PREVIEW_REPLACE = ConflictFiles.Replace(
    sourceLabelRes = R.string.file_job_conflict_copying,
    source = ConflictFile("20:53 · 1.23 MB", isNewer = true) { PreviewIcon("application/pdf".asMimeType()) },
    target = ConflictFile("Dec 31, 2025 · 12.3 MB") { PreviewIcon("application/pdf".asMimeType()) },
)

private val PREVIEW_MERGE = ConflictFiles.Merge(
    ConflictFile("to /storage/emulated/0/Download") { PreviewIcon(MimeType.DIRECTORY) }
)

private val PREVIEW_FILE_ON_FOLDER = ConflictFiles.Replace(
    sourceLabelRes = R.string.file_job_conflict_copying,
    source = ConflictFile("20:53 · 1.23 MB") { PreviewIcon("application/pdf".asMimeType()) },
    target = ConflictFile(null) { PreviewIcon(MimeType.DIRECTORY) },
)

@Composable
private fun PreviewIcon(mimeType: MimeType) {
    Image(
        painter = painterResource(mimeType.iconRes),
        contentDescription = null,
        modifier = Modifier
            .padding(12.dp)
            .size(24.dp),
    )
}

@PreviewLightDark
@Composable
private fun FileJobConflictPageNarrowPreview() {
    FileJobConflictPreview("report.pdf", PREVIEW_REPLACE, isWide = false)
}

@PreviewLightDark
@Composable
private fun FileJobConflictPageWidePreview() {
    FileJobConflictPreview("report.pdf", PREVIEW_REPLACE, isWide = true)
}

@PreviewLightDark
@Composable
private fun FileJobConflictPageFolderPreview() {
    FileJobConflictPreview("Photos", PREVIEW_MERGE, isWide = false)
}

@PreviewLightDark
@Composable
private fun FileJobConflictPageFileOnFolderPreview() {
    FileJobConflictPreview("report", PREVIEW_FILE_ON_FOLDER, isWide = false, canMergeOrReplace = false)
}

// Карандаш нажат: поле имени, главная кнопка — «Переименовать», флажок недоступен
@PreviewLightDark
@Composable
private fun FileJobConflictPageRenamePreview() {
    FileJobConflictPreview("report.pdf", PREVIEW_REPLACE, isWide = false, newName = "report/2.pdf")
}

@Composable
private fun FileJobConflictPreview(
    name: String,
    files: ConflictFiles,
    isWide: Boolean,
    canMergeOrReplace: Boolean = true,
    newName: String? = null,
) {
    PagePreview(
        title = stringResource(conflictTitleRes(files is ConflictFiles.Merge || !canMergeOrReplace)),
        isDialog = true,
        width = if (isWide) WIDE_DIALOG_WIDTH else 328.dp, // телефон 360 dp без полей
        hasCancel = true,
    ) {
        FileJobConflictPageContent(
            name = name,
            files = files,
            canMergeOrReplace = canMergeOrReplace,
            canApplyToAll = true,
            isAll = false,
            isWide = isWide,
            rename = ConflictRename(
                isOpen = newName != null,
                state = rememberTextFieldState(newName.orEmpty()),
                errorRes = if (newName != null) R.string.file_name_error_invalid else null,
                onOpenChange = {},
                onConfirm = null,
            ),
            onAllChange = {},
            onAnswer = {},
        )
    }
}
