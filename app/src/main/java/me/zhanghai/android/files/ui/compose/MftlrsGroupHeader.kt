/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import me.zhanghai.android.files.ui.theme.MFTLRS_GROUP_HEADER_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_SECTION_DIVIDER_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Заголовок группы строк, которая не сворачивается (разделы настроек): как MftlrsSectionHeader без стрелки —
// разделитель (у первой группы — нет), название titleSmall primary
@Composable
fun MftlrsGroupHeader(title: String, hasDivider: Boolean = true) {
    Column {
        if (hasDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = MFTLRS_SECTION_DIVIDER_GAP),
            )
        }
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MFTLRS_GROUP_HEADER_MIN_HEIGHT)
                .padding(horizontal = MFTLRS_SIDE_PADDING)
                .wrapContentHeight(Alignment.CenterVertically)
                .semantics { heading() },
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}
