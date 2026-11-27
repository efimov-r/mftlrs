/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.CreateSymbolicLinksError
import me.zhanghai.android.files.ui.compose.MftlrsSegmentedRow

// Общее у окна «Создать ссылки здесь» (page/CreateLinksPage) и «+» → «Ссылка» (page/CreateLinkPage)

// «Абсолютная | Относительная» — как записать цель в новую ссылку
@Composable
internal fun SymbolicLinkKindRow(isRelative: Boolean, onIsRelativeChange: (Boolean) -> Unit) {
    MftlrsSegmentedRow(
        options = listOf(false, true),
        selected = isRelative,
        label = {
            stringResource(if (it) R.string.file_list_create_link_relative else R.string.file_list_create_link_absolute)
        },
        onSelect = onIsRelativeChange,
    )
}

// Что запишется в ссылку: «→ /data/…/target.txt» или «→ ../target.txt». Одной строкой, сокращение посередине:
// высота не меняется при переключении «Абсолютная | Относительная». Пустая цель — пустая строка той же высоты
@Composable
internal fun SymbolicLinkTargetLine(targetString: String, modifier: Modifier = Modifier) {
    Text(
        text = if (targetString.isEmpty()) {
            ""
        } else {
            stringResource(R.string.file_item_description_symbolic_link_format, targetString)
        },
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        softWrap = false,
        style = MaterialTheme.typography.bodyMedium,
    )
}

// Что не вышло — крупно, цветом ошибки; ниже мелко причина от системы
@Composable
internal fun CreateLinksErrorText(error: CreateSymbolicLinksError) {
    val message = when {
        error.failedNames.isEmpty() -> stringResource(R.string.file_list_create_link_timeout)
        error.totalCount == 1 -> stringResource(R.string.file_list_create_link_error)
        else -> stringResource(
            R.string.file_list_create_links_error_format, error.failedNames.size, error.totalCount,
            error.failedNames.joinToString(", "),
        )
    }
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
    )
    error.reason?.let {
        Text(
            text = it,
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
