/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP

// Строка-переход на страницу или экран: текст, под ним значение в одну строку, стрелка справа; нажимается вся
// («Изменить цель» у ссылки, пункты настроек)
@Composable
fun MftlrsNavigationRow(text: String, supportingText: String? = null, onClick: () -> Unit) {
    MftlrsTextRow(
        text = text,
        onClick = onClick,
        supportingText = supportingText,
        supportingMaxLines = 1,
        trailing = { MftlrsNavigationArrow() },
    )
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
