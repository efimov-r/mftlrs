/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.errorReason
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.SeparateWindows
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ClosedFolderProblem
import me.zhanghai.android.files.provider.root.ClosedFolderState
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.provider.root.ShizukuFileServiceLauncher
import me.zhanghai.android.files.settings.ChangeClosedFolderAccessPage
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.startActivitySafe

// Нажатие на метку «Shizuku» или «Root» (ClosedFolderLabel): работает ли доступ к закрытым папкам, что сделать, если нет,
// и «Обычный доступ» — выключить его. По центру в любом окне — это сообщение о состоянии (владелец, 2026-12-31).
// Состояние живое: Shizuku запустили — окно говорит уже об этом
@Parcelize
internal data object ClosedFolderPage : MftlrsPage {
    override val isCentered: Boolean
        get() = true

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String {
        val state by ClosedFolders.state.collectAsState()
        return closedFolderTitle(state)
    }

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val viewModel = LocalFileListViewModel.current
        val state by ClosedFolders.state.collectAsState()
        // Доступ выключили в другом окне — говорить не о чем
        if (state.access == ClosedFolderAccess.ORDINARY) LaunchedEffect(Unit) { close() }

        ClosedFolderPageContent(
            state = state,
            hasOtherWindows = remember { SeparateWindows.hasSeveral(context) },
            onFix = { state.problem?.let { fixClosedFolders(it, context) } },
            // Идёт операция — тот же вопрос, что при смене в настройках
            onOrdinaryAccess = {
                if (FileJobService.runningJobCount > 0) {
                    open(ChangeClosedFolderAccessPage(ClosedFolderAccess.ORDINARY, isFromLabel = true))
                } else {
                    viewModel.switchToOrdinaryAccess()
                    close()
                }
            },
            onClose = { close() },
        )
    }
}

@Composable
private fun ClosedFolderPageContent(
    state: ClosedFolderState,
    hasOtherWindows: Boolean,
    onFix: () -> Unit,
    onOrdinaryAccess: () -> Unit,
    onClose: () -> Unit,
) {
    val fixText = state.problem?.let { stringResource(it.fixTextRes) }
    MftlrsChoice(
        buttons = listOfNotNull(
            fixText?.let { MftlrsChoiceButton(it, MftlrsChoiceRole.PRIMARY, onFix) },
            MftlrsChoiceButton(
                stringResource(R.string.closed_folders_ordinary_access), MftlrsChoiceRole.SECONDARY, onOrdinaryAccess
            ),
            MftlrsChoiceButton(stringResource(R.string.close), MftlrsChoiceRole.CANCEL, onClose),
        ),
    ) {
        val messageRes = closedFolderMessageRes(state)
        if (messageRes != null) {
            Text(
                text = stringResource(messageRes),
                modifier = Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (hasOtherWindows) {
            Text(
                text = stringResource(R.string.closed_folders_all_windows),
                modifier = Modifier.padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

// Заголовок окна; он же — описание метки для TalkBack
@Composable
internal fun closedFolderTitle(state: ClosedFolderState): String =
    stringResource(
        when (state.problem) {
            null -> if (state.access == ClosedFolderAccess.ROOT) {
                R.string.closed_folders_root_title
            } else {
                R.string.closed_folders_shizuku_title
            }
            ClosedFolderProblem.SHIZUKU_STOPPED -> R.string.closed_folders_shizuku_stopped_title
            ClosedFolderProblem.SHIZUKU_NOT_INSTALLED, ClosedFolderProblem.SHIZUKU_DENIED,
            ClosedFolderProblem.ROOT_DENIED, ClosedFolderProblem.LAUNCH_FAILED -> state.problem.errorReason.textRes
        }
    )

// null — Shizuku ещё не ответил (первые секунды после запуска mftlrs): сказать пока нечего
@StringRes
private fun closedFolderMessageRes(state: ClosedFolderState): Int? = when {
    state.problem == ClosedFolderProblem.SHIZUKU_STOPPED -> R.string.closed_folders_shizuku_stopped_message
    state.problem != null -> R.string.closed_folders_unavailable_message
    state.access == ClosedFolderAccess.ROOT ->
        if (state.isWorking) R.string.closed_folders_root_message else R.string.closed_folders_root_unused_message
    state.isWorking -> R.string.closed_folders_shizuku_message
    else -> null
}

// Чем помочь: кнопка окна и кнопка вместо «Повторить» у ошибки на экране папки (FileListContent)
@get:StringRes
internal val ClosedFolderProblem.fixTextRes: Int
    get() = when (this) {
        ClosedFolderProblem.SHIZUKU_STOPPED -> R.string.closed_folders_open_shizuku
        ClosedFolderProblem.SHIZUKU_NOT_INSTALLED -> R.string.settings_shizuku_install_title
        ClosedFolderProblem.SHIZUKU_DENIED -> R.string.permission_allow
        ClosedFolderProblem.ROOT_DENIED, ClosedFolderProblem.LAUNCH_FAILED -> R.string.closed_folders_try_again
    }

// Помогло — метка зеленеет, а папка с ошибкой перечитывается сама (FileListViewModel)
internal fun fixClosedFolders(problem: ClosedFolderProblem, context: Context) {
    when (problem) {
        ClosedFolderProblem.SHIZUKU_STOPPED, ClosedFolderProblem.SHIZUKU_NOT_INSTALLED ->
            context.startActivitySafe(ShizukuFileServiceLauncher.createOpenIntent())
        ClosedFolderProblem.SHIZUKU_DENIED, ClosedFolderProblem.ROOT_DENIED, ClosedFolderProblem.LAUNCH_FAILED ->
            ClosedFolders.requestAccess()
    }
}

@Composable
private fun ClosedFolderPagePreview(state: ClosedFolderState, hasOtherWindows: Boolean = false) {
    PagePreview(
        title = closedFolderTitle(state),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        ClosedFolderPageContent(state, hasOtherWindows, onFix = {}, onOrdinaryAccess = {}, onClose = {})
    }
}

@PreviewLightDark
@Composable
private fun ClosedFolderPageWorkingPreview() {
    ClosedFolderPagePreview(ClosedFolderState(ClosedFolderAccess.SHIZUKU, isWorking = true), hasOtherWindows = true)
}

@PreviewLightDark
@Composable
private fun ClosedFolderPageStoppedPreview() {
    ClosedFolderPagePreview(ClosedFolderState(ClosedFolderAccess.SHIZUKU, problem = ClosedFolderProblem.SHIZUKU_STOPPED))
}
