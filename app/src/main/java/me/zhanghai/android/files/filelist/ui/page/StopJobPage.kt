/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobProgresses
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.FileJobStopKind
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.rememberMftlrsLastNonNull
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview

// ✕ на островке: операция уже на паузе (FileListViewModel.onJobClose), в окне — сколько сделано и что останется. По
// центру и в узком окне: островок остаётся виден — полоса и «Приостановлено» на нём, в окне этого нет. Тап мимо ничего не
// делает. Закрыли окно («Продолжить», «Назад») — операция идёт дальше: это делает FileListViewModel. Продолжили или
// остановили в другом месте (уведомление, другое окно) — окно закрывается само
@Parcelize
internal data class StopJobPage(val jobId: Int, val kind: FileJobStopKind) : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isDismissibleOutside: Boolean
        get() = false

    @Composable
    override fun title(): String =
        stringResource(
            when (kind) {
                FileJobStopKind.COPY -> R.string.file_job_stop_copy_title
                FileJobStopKind.EXTRACT -> R.string.file_job_stop_extract_title
                FileJobStopKind.MOVE -> R.string.file_job_stop_move_title
                FileJobStopKind.ARCHIVE -> R.string.file_job_stop_archive_title
                FileJobStopKind.CHANGE -> R.string.file_job_stop_title
            }
        )

    @Composable
    override fun MftlrsPageScope.Content() {
        val runningJob by remember(jobId) { FileJobProgresses.running(jobId) }
            .collectAsStateWithLifecycle(initialValue = remember(jobId) { FileJobProgresses.findRunning(jobId) })
        val pausedJob = runningJob?.takeIf { it.pause != null }
        val isOver = pausedJob == null
        LaunchedEffect(isOver) { if (isOver) close() }
        val job = rememberMftlrsLastNonNull(pausedJob) ?: return // окно уходит — с последними числами

        StopJobPageContent(
            title = job.title.takeUnless { isNoteEnough(kind, job.doneCount) },
            note = stopNote(kind, job.doneCount, job.fileCount, job.stopQuestion?.targetName.orEmpty()),
            buttonsInRow = isWide,
            onStop = {
                // Сначала остановить: закрытое окно продолжает операцию. Кончилась — её строку на островке не трогать
                if (runningJob != null) FileJobService.cancelJob(jobId)
                close()
            },
            onContinue = { close() },
        )
    }
}

// Готовые файлы уже есть: сколько и где останутся — в самом пояснении, заголовок операции его только повторял бы
private fun isNoteEnough(kind: FileJobStopKind, doneCount: Int): Boolean =
    when (kind) {
        FileJobStopKind.COPY, FileJobStopKind.EXTRACT, FileJobStopKind.MOVE -> doneCount > 0
        FileJobStopKind.ARCHIVE, FileJobStopKind.CHANGE -> false
    }

// Что останется, если остановить
@Composable
private fun stopNote(kind: FileJobStopKind, doneCount: Int, fileCount: Int, targetName: String): String {
    val noteRes = when (kind) {
        FileJobStopKind.ARCHIVE -> return stringResource(R.string.file_job_stop_archive_note)
        FileJobStopKind.COPY -> R.string.file_job_stop_copy_note_format
        FileJobStopKind.EXTRACT -> R.string.file_job_stop_extract_note_format
        FileJobStopKind.MOVE -> R.string.file_job_stop_move_note_format
        FileJobStopKind.CHANGE -> R.string.file_job_stop_change_note_format
    }
    if (doneCount == 0) return stringResource(R.string.file_job_stop_none_note)
    return stringResource(noteRes, doneCount, fileCount, targetName)
}

@Composable
private fun StopJobPageContent(
    title: String?, // заголовок операции, как на островке
    note: String,
    buttonsInRow: Boolean,
    onStop: () -> Unit,
    onContinue: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.stop), MftlrsChoiceRole.PRIMARY, onStop),
            MftlrsChoiceButton(stringResource(R.string.file_job_stop_continue), MftlrsChoiceRole.CANCEL, onContinue),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        if (title != null) Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = note,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun StopJobPageMovePreview() {
    PagePreview(
        title = stringResource(R.string.file_job_stop_move_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        StopJobPageContent(
            title = null,
            note = stopNote(FileJobStopKind.MOVE, doneCount = 12, fileCount = 40, targetName = "Download"),
            buttonsInRow = false,
            onStop = {},
            onContinue = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun StopJobPageArchivePreview() {
    PagePreview(
        title = stringResource(R.string.file_job_stop_archive_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        StopJobPageContent(
            title = stringResource(R.string.file_job_island_prepare_archive_format, "photos.zip"),
            note = stopNote(FileJobStopKind.ARCHIVE, doneCount = 12, fileCount = 40, targetName = ""),
            buttonsInRow = true,
            onStop = {},
            onContinue = {},
        )
    }
}
