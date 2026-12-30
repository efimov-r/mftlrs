/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.EncodingList
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope

// Кодировка FTP-сервера поверх его формы: кодировки Java для имён файлов, выбор — назад в форму (FtpServerPage, PageResultEffect)
@Parcelize
internal data class FtpEncodingPage(private val selected: String) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.storage_edit_ftp_server_encoding)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    override val isSheetDraggedByContent: Boolean
        get() = false // под списком — форма с введённым

    @Composable
    override fun MftlrsPageScope.Content() {
        EncodingList(selected = selected) {
            backWithResult(it)
            true
        }
    }
}
