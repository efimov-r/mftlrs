/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Encodings
import me.zhanghai.android.files.ui.compose.MftlrsFilledTonalButton
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.ui.theme.MftlrsTheme

// Полоска под шапкой редактора: файл не в UTF-8, править его нельзя, пока не выбрана кодировка
@Composable
internal fun TextEncodingBar(onChooseClick: () -> Unit) {
    LaunchedEffect(Unit) { Encodings.load() } // заранее, в фоне: страница откроется сразу со списком

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(MFTLRS_ICON_TEXT_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.text_editor_not_utf8),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            MftlrsFilledTonalButton(onClick = onChooseClick) {
                Text(text = stringResource(R.string.text_editor_choose_encoding))
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun TextEncodingBarPreview() {
    MftlrsTheme { TextEncodingBar(onChooseClick = {}) }
}
