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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.errorText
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

private val CHECKSUM_GROUPS = listOf(CHECKSUM_MAIN_ALGORITHMS, CHECKSUM_OTHER_ALGORITHMS)

// Раздел «Контрольные суммы» (была вкладка, FilePropertiesChecksumTabFragment): SHA-256 — при раскрытии, с прогрессом;
// остальные — кнопкой; если рядом нашёлся файл сумм — его алгоритм считается в тот же проход, ниже строка сверки; поле
// сравнения с любой посчитанной. Когда считать и отменять — решает FilePropertiesPage по раскрытию раздела
@Composable
internal fun FilePropertiesChecksumSection(viewModel: FilePropertiesChecksumViewModel, size: Long) {
    val state by viewModel.state.collectAsState()
    val compareState = rememberMftlrsPageTextFieldState("checksumCompare")
    // Один проход — одна полоса прогресса и одна ошибка: в первой группе, которую они касаются
    val progressGroup = CHECKSUM_GROUPS.firstOrNull { group -> group.any { it in state.running } }
    val failure = state.failure
    val failureGroup = failure?.let { CHECKSUM_GROUPS.firstOrNull { group -> group.any { it in failure.algorithms } } }

    Column {
        CHECKSUM_GROUPS.forEach { group ->
            ChecksumGroup(
                algorithms = group,
                state = state,
                showsProgress = group == progressGroup,
                showsFailure = group == failureGroup,
                hasCalculateButton = group != CHECKSUM_MAIN_ALGORITHMS && state.running.isEmpty(),
                onCalculate = { viewModel.calculate(it, size) },
            )
        }
        ExpectedChecksumItem(state)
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

// Группа сумм: посчитанные — строками; остальные — полоса прогресса (идёт счёт, showsProgress), ошибка с «Повторить»
// (showsFailure) или, если hasCalculateButton, кнопка «Посчитать …» с их названиями. onCalculate — и «Посчитать», и
// «Повторить»
@Composable
private fun ChecksumGroup(
    algorithms: Set<ChecksumAlgorithm>,
    state: ChecksumState,
    showsProgress: Boolean,
    showsFailure: Boolean,
    hasCalculateButton: Boolean,
    onCalculate: (Set<ChecksumAlgorithm>) -> Unit,
) {
    algorithms.sortedBy { it.ordinal }.forEach { algorithm ->
        state.checksums[algorithm]?.let { checksum ->
            FilePropertyItem(stringResource(algorithm.nameRes), checksum, copyText = checksum, isMonospace = true)
        }
    }
    val remaining = algorithms - state.checksums.keys
    val failure = state.failure

    when {
        showsProgress -> ChecksumProgress(algorithmNames(state.running), state.progress)
        showsFailure && failure != null ->
            Column(modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp)) {
                Text(
                    text = algorithmNames(failure.algorithms),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = failure.throwable.errorText(LocalContext.current),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                MftlrsOutlinedButton(onClick = { onCalculate(failure.algorithms) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.retry))
                }
            }
        remaining.isNotEmpty() && hasCalculateButton ->
            MftlrsOutlinedButton(
                onClick = { onCalculate(remaining) },
                modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.file_properties_checksum_calculate_format, algorithmNames(remaining)))
            }
    }
}

// «Сверка с SHA256SUMS: совпадает» — когда сумма нужного алгоритма посчитана; не совпала — пояснение цветом ошибки
@Composable
private fun ExpectedChecksumItem(state: ChecksumState) {
    val expected = state.expected ?: return
    val checksum = state.checksums[expected.algorithm] ?: return
    val isMatch = checksum.equals(expected.checksum, true)
    FilePropertyItem(
        label = stringResource(R.string.file_properties_checksum_verify_format, expected.fileName),
        text = stringResource(
            if (isMatch) R.string.file_properties_checksum_verify_match else R.string.file_properties_checksum_verify_mismatch
        ),
        errorText = if (isMatch) null else stringResource(R.string.file_properties_checksum_verify_mismatch_explanation),
    )
}

@Composable
private fun algorithmNames(algorithms: Set<ChecksumAlgorithm>): String =
    algorithms.sortedBy { it.ordinal }.map { stringResource(it.nameRes) }.joinToString(", ")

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
