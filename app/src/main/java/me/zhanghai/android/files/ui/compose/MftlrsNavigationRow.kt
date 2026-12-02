/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Строка-переход на страницу: текст bodyLarge и стрелка справа, нажимается вся («Изменить цель» у ссылки)
@Composable
fun MftlrsNavigationRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = MFTLRS_SIDE_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        MftlrsNavigationArrow()
    }
}

// Стрелка «›» справа у строки-перехода, с зазором от текста
@Composable
fun MftlrsNavigationArrow() {
    Icon(
        painter = painterResource(R.drawable.chevron_right_icon_control_normal_24dp),
        contentDescription = null,
        modifier = Modifier.padding(start = MFTLRS_ICON_TEXT_GAP),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
