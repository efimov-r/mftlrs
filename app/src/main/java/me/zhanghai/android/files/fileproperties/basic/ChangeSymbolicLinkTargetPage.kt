/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.basic

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.FileSystemException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.resolveSymbolicLinkTarget
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.createSymbolicLink
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.ui.compose.MftlrsErrorText
import me.zhanghai.android.files.ui.compose.rememberMftlrsButtonWork
import me.zhanghai.android.files.ui.compose.rememberMftlrsHeld
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import java.io.IOException

private val log = Logger("Properties")

private const val CHANGE_TIMEOUT_MILLIS = 15_000L // окно больше не ждёт хранилище, как у создания ссылок

// «Изменить цель» ссылки поверх «Свойств» (был диалог): поле с прежней целью, выделена целиком; новая цель — строка как
// есть. Под полем — куда ссылка будет вести полным путём, а у относительной ещё папка, от которой она отсчитывается
// (папка ссылки, не меняется). Пустая — ошибка под полем, прежняя — назад без изменений. Ссылка меняется в ViewModel
// страницы, «ОК» тем временем работает (MftlrsButtonWork): получилось — назад к «Свойствам» (они перечитают файл), не
// вышло или хранилище не ответило за 15 с — ошибка в окне и «Повторить», как у создания ссылок (владелец, 2026-12-19);
// правка поля ошибку убирает
@Parcelize
internal data class ChangeSymbolicLinkTargetPage(val file: FileItem) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_properties_basic_change_symbolic_link_target)

    @Composable
    override fun MftlrsPageScope.Content() {
        val target = file.symbolicLinkTarget.orEmpty()
        val state = rememberMftlrsPageTextFieldState("target", target, TextRange(0, target.length))
        val viewModel = viewModel { ChangeSymbolicLinkTargetViewModel() }
        val change by viewModel.change.collectAsState()
        val work = rememberMftlrsButtonWork(change.isChanging || change.isChanged) // заменена — работает, пока окно уходит
        val error = rememberMftlrsHeld(change.error, work)

        LaunchedEffect(change.isChanged) {
            if (change.isChanged) back()
        }
        LaunchedEffect(state) {
            snapshotFlow { state.text.toString() }
                .drop(1)
                .collect { viewModel.clearError() }
        }

        val newTarget = state.text.toString()
        val okText = stringResource(android.R.string.ok)
        val retryText = stringResource(R.string.retry)
        MftlrsChildPageContent {
            // finish — ничего: назад страница уходит сама — сразу (цель та же) или когда ссылка заменена
            MftlrsPageInput(
                state = state,
                confirmText = if (error != null) retryText else okText,
                onConfirm = {
                    when {
                        newTarget.isEmpty() -> R.string.file_list_path_error_empty
                        newTarget == target -> {
                            back()
                            null
                        }
                        else -> {
                            viewModel.change(file.path, newTarget)
                            null
                        }
                    }
                },
                finish = {},
                onCancel = { back() },
                otherConfirmTexts = listOf(okText, retryText),
                work = work,
            ) {
                if (newTarget.isNotEmpty()) TargetInfo(file.path, newTarget)
                error?.let { ChangeTargetErrorText(it) }
            }
        }
    }
}

// Относительная — подпись и папка ссылки (от неё отсчёт), ниже «→ полный путь»; абсолютная — только «→ путь»
@Composable
private fun TargetInfo(linkPath: Path, target: String) {
    val resolved = runCatching { linkPath.resolveSymbolicLinkTarget(target).toUserFriendlyString() }.getOrNull()
    Column {
        if (!target.startsWith('/')) {
            Text(
                text = stringResource(R.string.file_properties_basic_change_symbolic_link_target_relative),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = linkPath.parent.toUserFriendlyString(),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        resolved?.let {
            Text(
                text = "→ $it",
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

// Не вышло — крупно, ниже мелко причина от системы; не ответило — что цель могла и не измениться
@Composable
private fun ChangeTargetErrorText(error: ChangeSymbolicLinkTargetError) {
    MftlrsErrorText(
        message = stringResource(
            if (error.reason != null) {
                R.string.file_properties_basic_change_symbolic_link_target_error
            } else {
                R.string.file_properties_basic_change_symbolic_link_target_timeout
            }
        ),
        reason = error.reason,
        modifier = Modifier.padding(top = 8.dp),
    )
}

// Своя у записи стека страниц: страницу закрыли — результат не нужен. Сетевой вызов не прервать — окно ждёт не дольше
// CHANGE_TIMEOUT_MILLIS, замена идёт дальше в фоне
internal class ChangeSymbolicLinkTargetViewModel : ViewModel() {
    private val _change = MutableStateFlow(SymbolicLinkTargetChange())
    val change: StateFlow<SymbolicLinkTargetChange> = _change.asStateFlow()

    // Повторное нажатие, пока идёт замена, — ничего
    fun change(path: Path, target: String) {
        val change = _change.value
        if (change.isChanging || change.isChanged) return

        _change.value = SymbolicLinkTargetChange(isChanging = true)
        viewModelScope.launch {
            // Не дочерняя: по таймауту окно перестаёт ждать, а замена идёт дальше
            val replacing = viewModelScope.async(Dispatchers.IO) { replaceSymbolicLink(path, target) }
            _change.value = try {
                if (withTimeoutOrNull(CHANGE_TIMEOUT_MILLIS) { replacing.await() } != null) {
                    SymbolicLinkTargetChange(isChanged = true)
                } else {
                    log.w { "Цель ссылки ${path.toLogString()}: хранилище не ответило за $CHANGE_TIMEOUT_MILLIS мс" }
                    SymbolicLinkTargetChange(error = ChangeSymbolicLinkTargetError(reason = null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // не только IOException: провайдер бросает и UnsupportedOperationException
                log.w(e) { "Цель ссылки ${path.toLogString()} не изменена" }
                val reason = (e as? FileSystemException)?.reason ?: e.message ?: e.javaClass.simpleName
                SymbolicLinkTargetChange(error = ChangeSymbolicLinkTargetError(reason))
            }
        }
    }

    // Поле изменилось: прежняя ошибка уходит
    fun clearError() {
        _change.update { if (it.error == null) it else it.copy(error = null) }
    }
}

// isChanging — ждём хранилище; error — не вышло, окно остаётся; isChanged — заменена, страница уходит
internal data class SymbolicLinkTargetChange(
    val isChanging: Boolean = false,
    val error: ChangeSymbolicLinkTargetError? = null,
    val isChanged: Boolean = false,
)

// reason = null — хранилище не ответило за CHANGE_TIMEOUT_MILLIS, цель могла и не измениться
internal data class ChangeSymbolicLinkTargetError(val reason: String?)

// Новая ссылка рядом под временным именем, затем переименование поверх старой: не создалась — старая цела
@Throws(IOException::class)
private fun replaceSymbolicLink(path: Path, target: String) {
    val temporaryPath = path.parent.resolve(".${path.fileName}.mftlrs-tmp")
    temporaryPath.createSymbolicLink(target.toByteString())
    try {
        temporaryPath.moveTo(path, StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS)
    } catch (e: Exception) {
        runCatching { temporaryPath.deleteIfExists() }
        throw e
    }
}
