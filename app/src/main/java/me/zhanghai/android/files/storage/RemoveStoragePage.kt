/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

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
import me.zhanghai.android.files.ui.compose.MftlrsRemoveQuestion
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.valueCompat

// «Удалить» на странице хранилища — вопрос: что удаляем (имя, путь или адрес), что сами файлы останутся, а у сервера —
// что параметры подключения придётся ввести заново (владелец, 2026-12-29). Узкое окно — диалог по центру над панелью
// хранилища, широкое — в том же диалоге. После удаления — назад мимо страницы хранилища
@Parcelize
internal data class RemoveStoragePage(private val storageId: Long) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.storage_remove_title)

    override val isCentered: Boolean
        get() = true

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
            isServer = serverProtocolName(storage) != null,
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
    isServer: Boolean,
    buttonsInRow: Boolean,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
) {
    MftlrsRemoveQuestion(
        name = name,
        location = address,
        note = stringResource(if (isServer) R.string.storage_remove_server_note else R.string.storage_remove_note),
        removeText = stringResource(R.string.remove),
        buttonsInRow = buttonsInRow,
        onRemove = onRemove,
        onCancel = onCancel,
    )
}

// Узкое окно: диалог над панелью хранилища, кнопки столбцом
@PreviewLightDark
@Composable
private fun RemoveStoragePageNarrowPreview() {
    PagePreview(
        title = stringResource(R.string.storage_remove_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasCancel = true,
    ) {
        RemoveStoragePageContent(
            name = "NAS",
            address = "SFTP · user@nas.local",
            isServer = true,
            buttonsInRow = false,
            onRemove = {},
            onCancel = {},
        )
    }
}

// Широкое окно: страница в том же диалоге, кнопки в ряд
@PreviewLightDark
@Composable
private fun RemoveStoragePageWidePreview() {
    PagePreview(
        title = stringResource(R.string.storage_remove_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
        hasBack = true,
        hasCancel = true,
    ) {
        RemoveStoragePageContent(
            name = "Work",
            address = "/storage/emulated/0/Work",
            isServer = false,
            buttonsInRow = true,
            onRemove = {},
            onCancel = {},
        )
    }
}
