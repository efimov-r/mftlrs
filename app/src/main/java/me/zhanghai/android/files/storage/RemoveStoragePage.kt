/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.valueCompat

// «Удалить» на странице хранилища в широком окне — вопрос в том же диалоге: что удаляем (имя, путь или адрес), что сами
// файлы останутся, кнопки в ряд. В узком окне подтверждение — на самой странице хранилища. После удаления — назад
// мимо страницы хранилища
@Parcelize
internal data class RemoveStoragePage(private val storageId: Long) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.storage_remove_title)

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true // тап мимо — к странице хранилища, а не закрыть все настройки

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val storage = remember { Settings.STORAGES.valueCompat.find { it.id == storageId } }
        if (storage == null) {
            LaunchedEffect(Unit) { back() }
            return
        }

        RemoveStoragePageContent(
            name = remember { storage.getName(context) },
            address = remember { storageAddress(storage) },
            buttonsInRow = isWide,
            onRemove = {
                Storages.remove(storage)
                backPast(StoragePage(storageId)) // сразу к списку: страница удалённого хранилища не нужна
            },
            onCancel = { back() },
        )
    }
}

@Composable
private fun RemoveStoragePageContent(
    name: String,
    address: String,
    buttonsInRow: Boolean,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(R.string.remove), MftlrsChoiceRole.PRIMARY, onRemove),
            MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onCancel),
        ),
        buttonsInRow = buttonsInRow,
    ) {
        Column {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = address,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            text = stringResource(R.string.storage_remove_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

// Диалог в широком окне: вопрос 400 dp, кнопки в ряд
@PreviewLightDark
@Composable
private fun RemoveStoragePagePreview() {
    PagePreview(
        title = stringResource(R.string.storage_remove_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasBack = true,
        hasCancel = true,
    ) {
        RemoveStoragePageContent(
            name = "NAS",
            address = "SFTP · user@nas.local",
            buttonsInRow = true,
            onRemove = {},
            onCancel = {},
        )
    }
}
