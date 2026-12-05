/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.util.valueCompat

// Кодировка имён файлов в архивах — страница поверх настроек: все кодировки Java по имени, выбор — сразу и назад
@Parcelize
internal data object ArchiveEncodingPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.settings_archive_file_name_encoding_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val selected = remember { Settings.ARCHIVE_FILE_NAME_ENCODING.valueCompat }
        EncodingList(selected = selected) {
            Settings.ARCHIVE_FILE_NAME_ENCODING.putValue(it)
            back()
        }
    }
}
