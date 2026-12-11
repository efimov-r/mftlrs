/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.Crossfade
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.util.copyText

// Кнопка-значок «Копировать» text; после нажатия значок на секунду — галочка цвета primary: системная плашка буфера
// есть не на всех прошивках, тост — только до Android 13. Повторное нажатие продлевает галочку
@Composable
fun MftlrsCopyButton(text: String) {
    val context = LocalContext.current
    var copyCount by remember { mutableIntStateOf(0) }
    var isCopied by remember { mutableStateOf(false) }

    LaunchedEffect(copyCount) {
        if (copyCount == 0) return@LaunchedEffect
        isCopied = true
        delay(COPIED_DURATION_MILLIS)
        isCopied = false
    }

    MftlrsIconButton(
        onClick = {
            clipboardManager.copyText(text, context)
            ++copyCount
        },
        label = stringResource(android.R.string.copy),
    ) {
        Crossfade(targetState = isCopied, label = "copied") { isCopied ->
            Icon(
                painter = painterResource(
                    if (isCopied) R.drawable.check_icon_control_normal_24dp else R.drawable.copy_icon_control_normal_24dp
                ),
                contentDescription = null,
                tint = if (isCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val COPIED_DURATION_MILLIS = 1000L
