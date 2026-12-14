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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.resolveSymbolicLinkTarget
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.provider.common.createSymbolicLink
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.showToast
import java.io.IOException

private val log = Logger("Properties")

// «Изменить цель» ссылки поверх «Свойств» (был диалог): поле с прежней целью, выделена целиком; новая цель — строка как
// есть. Под полем — куда ссылка будет вести полным путём, а у относительной ещё папка, от которой она отсчитывается
// (папка ссылки, не меняется). Пустая — ошибка под полем, прежняя — назад без изменений. Ссылка меняется в ViewModel
// страницы: получилось — назад к «Свойствам» (они перечитают файл), ошибка — тост, страница остаётся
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

        val newTarget = state.text.toString()
        MftlrsChildPageContent {
            // finish — ничего: назад страница уходит сама — сразу (цель та же) или когда ссылка заменена
            MftlrsPageInput(
                state = state,
                confirmText = stringResource(android.R.string.ok),
                onConfirm = {
                    when {
                        newTarget.isEmpty() -> R.string.file_list_path_error_empty
                        newTarget == target -> {
                            back()
                            null
                        }
                        else -> {
                            viewModel.change(file.path, newTarget) { back() }
                            null
                        }
                    }
                },
                finish = {},
                onCancel = { back() },
            ) {
                if (newTarget.isNotEmpty()) TargetInfo(file.path, newTarget)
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

class ChangeSymbolicLinkTargetViewModel : ViewModel() {
    private var isChanging = false

    // Повторное нажатие, пока идёт замена, — ничего
    fun change(path: Path, target: String, onSuccess: () -> Unit) {
        if (isChanging) return
        isChanging = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { replaceSymbolicLink(path, target) }
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // не только IOException: провайдер бросает и UnsupportedOperationException
                log.w(e) { "Цель ссылки ${path.toLogString()} не изменена" }
                val reason = (e as? FileSystemException)?.reason ?: e.message ?: e.javaClass.simpleName
                application.showToast(
                    application.getString(R.string.file_properties_basic_change_symbolic_link_target_error_format, reason)
                )
            } finally {
                isChanging = false
            }
        }
    }
}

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
