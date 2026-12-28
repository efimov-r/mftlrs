/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.formatShortTime
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.errorText
import me.zhanghai.android.files.ui.compose.MftlrsRefreshButton
import java.time.Instant

// Отметка на островке (FileListIsland), что список на экране — прежний: «Список не обновлён», под ним причина красным и
// время списка, справа ↻. Поиск оборвался — «Найдено не всё» и причина, без времени (владелец, 2026-12-29). Как строка
// ошибки операции, но без полосы. Повтор показывает сам ↻ (крутится, тап — стоп), причина видна до ответа. ✕ нет:
// закрыл — и старый или неполный список снова выглядит свежим и полным. Ширина — вся, что даёт плашка: ↻ на месте,
// когда операции над отметкой приходят и уходят

private val LINE_GAP = 2.dp
private val DOT_GAP = 3.dp // как пробел bodySmall
private const val DOT = "\u00A0·" // точка — в конце строки, а не в начале следующей, как в TransferText

@Composable
internal fun FileListRefreshFailurePart(
    failure: FileListUiState.RefreshFailure,
    onRetry: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val titleRes = if (failure.isSearch) R.string.file_list_search_incomplete else R.string.file_list_refresh_failed

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = PART_VERTICAL_PADDING)
            .padding(start = ROW_START_PADDING, end = ROW_END_PADDING)
            .heightIn(min = TRAILING_SIZE),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .weight(1f)
                .padding(vertical = ROW_VERTICAL_PADDING),
        ) {
            Text(
                text = stringResource(titleRes),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(LINE_GAP))
            // Причина не влезла рядом со временем — время строкой ниже: обрезать его нельзя, а причина — главное
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DOT_GAP)) {
                ReasonText(failure.error.errorText(context), hasDot = !failure.isSearch)
                if (!failure.isSearch) {
                    val listTime = Instant.ofEpochMilli(failure.listTimeMillis).formatShortTime(context)
                    Text(
                        text = stringResource(R.string.file_list_refresh_failed_time_format, listTime),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        MftlrsRefreshButton(
            isWorking = failure.isRetrying,
            onRefresh = onRetry,
            onStop = onStop,
            stopLabel = stringResource(R.string.stop),
            modifier = Modifier.size(TRAILING_SIZE),
            tint = MaterialTheme.colorScheme.onSurfaceVariant, // как ✕ операций
        )
    }
}

@Composable
private fun ReasonText(text: String, hasDot: Boolean) {
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = buildAnnotatedString {
            append(text)
            if (hasDot) withStyle(SpanStyle(color = dotColor)) { append(DOT) }
        },
        color = MaterialTheme.colorScheme.error,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall,
    )
}
