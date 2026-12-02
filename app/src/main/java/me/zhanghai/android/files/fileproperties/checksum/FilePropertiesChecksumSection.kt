/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.checksum

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.fileproperties.ChecksumCompareResult
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.compareChecksum
import me.zhanghai.android.files.ui.compose.MftlrsOutlinedButton
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

fun isChecksumSectionAvailable(file: FileItem): Boolean = file.attributes.isRegularFile

// Считается сразу при раскрытии раздела
internal val CHECKSUM_MAIN_ALGORITHMS = setOf(ChecksumAlgorithm.SHA256)

// Остальные — по кнопке, все вместе за один проход
private val CHECKSUM_OTHER_ALGORITHMS = ChecksumAlgorithm.entries.toSet() - CHECKSUM_MAIN_ALGORITHMS

// Раздел «Контрольные суммы» (была вкладка, FilePropertiesChecksumTabFragment): SHA-256 — при раскрытии, с прогрессом;
// CRC32, MD5, SHA-1, SHA-512 — кнопкой; поле сравнения с любой посчитанной. Когда считать и отменять — решает
// FilePropertiesPage по раскрытию раздела
@Composable
internal fun FilePropertiesChecksumSection(viewModel: FilePropertiesChecksumViewModel, size: Long) {
    val state by viewModel.state.collectAsState()
    val compareState = rememberMftlrsPageTextFieldState("checksumCompare")

    Column {
        ChecksumGroup(CHECKSUM_MAIN_ALGORITHMS, state, hasCalculateButton = false) {
            viewModel.calculate(CHECKSUM_MAIN_ALGORITHMS, size)
        }
        ChecksumGroup(CHECKSUM_OTHER_ALGORITHMS, state, hasCalculateButton = state.running.isEmpty()) {
            viewModel.calculate(CHECKSUM_OTHER_ALGORITHMS, size)
        }
        val result = compareChecksum(state.checksums, compareState.text.toString())
        MftlrsTextField(
            state = compareState,
            modifier = Modifier.padding(start = MFTLRS_SIDE_PADDING, top = 8.dp, end = MFTLRS_SIDE_PADDING),
            label = stringResource(R.string.file_properties_checksum_compare),
            placeholder = stringResource(R.string.file_properties_checksum_compare_placeholder),
            supportingText = when (result) {
                ChecksumCompareResult.Empty -> ""
                is ChecksumCompareResult.Match ->
                    stringResource(
                        R.string.file_properties_checksum_compare_match_format,
                        stringResource(result.algorithm.nameRes),
                    )
                is ChecksumCompareResult.PrefixMatch ->
                    stringResource(
                        R.string.file_properties_checksum_compare_prefix_match_format,
                        stringResource(result.algorithm.nameRes),
                    )
                ChecksumCompareResult.NoMatch -> stringResource(R.string.file_properties_checksum_compare_no_match)
            },
            isError = result == ChecksumCompareResult.NoMatch,
        )
    }
}

// Набор сумм: посчитаны — строки; считаются — названия и прогресс; ошибка — текст и «Повторить»; иначе, если
// hasCalculateButton, кнопка «Посчитать …» с названиями (нет — набор считается сам или идёт другой счёт). onCalculate —
// и «Посчитать», и «Повторить»
@Composable
private fun ChecksumGroup(
    algorithms: Set<ChecksumAlgorithm>,
    state: ChecksumState,
    hasCalculateButton: Boolean,
    onCalculate: () -> Unit,
) {
    val names = algorithms.sortedBy { it.ordinal }.map { stringResource(it.nameRes) }.joinToString(", ")
    val failure = state.failure

    when {
        algorithms.all { it in state.checksums } ->
            algorithms.sortedBy { it.ordinal }.forEach { algorithm ->
                val checksum = state.checksums.getValue(algorithm)
                FilePropertyItem(stringResource(algorithm.nameRes), checksum, copyText = checksum, isMonospace = true)
            }
        state.running == algorithms -> ChecksumProgress(names, state.progress)
        failure != null && failure.algorithms == algorithms ->
            Column(modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp)) {
                Text(
                    text = names,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = failure.throwable.message ?: failure.throwable.toString(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                MftlrsOutlinedButton(onClick = onCalculate, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.retry))
                }
            }
        hasCalculateButton ->
            MftlrsOutlinedButton(
                onClick = onCalculate,
                modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.file_properties_checksum_calculate_format, names))
            }
    }
}

// Идёт счёт: названия мелко, под ними полоса прогресса (progress = null — без доли)
@Composable
private fun ChecksumProgress(names: String, progress: Float?) {
    Column(modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp)) {
        Text(
            text = names,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            )
        }
    }
}
