/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.checksum

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.fileproperties.ChecksumCompareResult
import me.zhanghai.android.files.fileproperties.FilePropertiesTab
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.compareChecksum
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

fun isChecksumTabAvailable(file: FileItem): Boolean = file.attributes.isRegularFile

// Вкладка «Контрольные суммы», была FilePropertiesChecksumTabFragment: суммы и поле для сравнения
// с любой из них
@Composable
internal fun FilePropertiesChecksumTab(file: FileItem) {
    val viewModel = viewModel { FilePropertiesChecksumTabViewModel(file.path) }
    val stateful by viewModel.checksumInfoLiveData.observeAsState()
    val compareState = rememberTextFieldState()

    FilePropertiesTab(stateful) { checksumInfo ->
        checksumInfo.checksums.forEach { (algorithm, checksum) ->
            FilePropertyItem(stringResource(algorithm.nameRes), checksum, copyText = checksum, isMonospace = true)
        }
        val result = compareChecksum(checksumInfo.checksums, compareState.text.toString())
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
