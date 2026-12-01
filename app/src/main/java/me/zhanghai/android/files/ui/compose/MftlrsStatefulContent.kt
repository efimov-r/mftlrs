/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Stateful

// Данные из Stateful: есть данные — content (и при повторной загрузке или ошибке, старые остаются), иначе по
// центру крутилка, текст ошибки или «Пусто», если isEmpty
@Composable
fun <T> MftlrsStatefulContent(
    stateful: Stateful<T>?,
    modifier: Modifier = Modifier,
    isEmpty: (T) -> Boolean = { false },
    content: @Composable (T) -> Unit,
) {
    val value = stateful?.value
    if (value != null && !isEmpty(value)) {
        Box(modifier, propagateMinConstraints = true) { content(value) }
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = MFTLRS_SIDE_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        when {
            value != null -> Text(stringResource(R.string.empty), style = MaterialTheme.typography.bodyLarge)
            stateful is Failure ->
                Text(
                    text = stateful.throwable.toString(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
            else -> CircularProgressIndicator()
        }
    }
}
