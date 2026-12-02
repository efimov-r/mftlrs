/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.apk

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.fileproperties.FilePropertiesChildPageContent
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.filePropertiesChildPageHeight
import me.zhanghai.android.files.fileproperties.rememberIsPageTransitionFinished
import me.zhanghai.android.files.ui.compose.MftlrsExpandableRow
import me.zhanghai.android.files.ui.compose.MftlrsStatefulContent
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.util.ParcelableParceler
import java.util.Locale

// Разрешения из APK поверх «Свойств» (был PermissionListDialogFragment, потом диалог): каждое — сворачиваемая строка
// с названием (без названия в системе — имя), раскрытое — имя с копированием и описание. Без деления на «опасные» и
// прочие. В поле страницы — путь и число для заголовка, список APK читает сам; показывает после сдвига страницы
@Parcelize
internal data class PermissionListPage(
    val apkPath: @WriteWith<ParcelableParceler> Path,
    val count: Int,
) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight =
        filePropertiesChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    @Composable
    override fun title(): String =
        pluralStringResource(R.plurals.file_properties_apk_requested_permissions_positive_format, count, count)

    @Composable
    override fun MftlrsPageScope.Content() {
        val apkViewModel = viewModel { FilePropertiesApkTabViewModel(apkPath) }
        val apkStateful by apkViewModel.apkInfoLiveData.observeAsState()
        val isListShown = rememberIsPageTransitionFinished()
        var expandedNames by rememberMftlrsPageState("expanded") { emptySet<String>() }

        FilePropertiesChildPageContent(isScrollable = false) {
            MftlrsStatefulContent(if (isListShown) apkStateful else null) { apkInfo ->
                val names = apkInfo.packageInfo.requestedPermissions.orEmpty().map { it.toString() }.toTypedArray()
                val viewModel = viewModel { PermissionListViewModel(names) }
                val stateful by viewModel.permissionListLiveData.observeAsState()
                MftlrsStatefulContent(stateful, isEmpty = { it.isEmpty() }) { permissions ->
                    LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
                        items(permissions) { permission ->
                            PermissionRow(
                                permission = permission,
                                isExpanded = permission.name in expandedNames,
                                onExpandedChange = { isExpanded ->
                                    expandedNames = if (isExpanded) {
                                        expandedNames + permission.name
                                    } else {
                                        expandedNames - permission.name
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(permission: PermissionItem, isExpanded: Boolean, onExpandedChange: (Boolean) -> Unit) {
    val label = permission.label
    MftlrsExpandableRow(
        title = label?.replaceFirstChar { it.titlecase(Locale.getDefault()) } ?: permission.name,
        isExpanded = isExpanded,
        onExpandedChange = onExpandedChange,
    ) {
        FilePropertyItem(
            label = stringResource(R.string.file_properties_basic_name),
            text = permission.name,
            copyText = permission.name,
            isMonospace = true,
        )
        permission.description?.takeIf { it.isNotEmpty() }?.let {
            FilePropertyItem(label = stringResource(R.string.file_properties_image_description), text = it)
        }
    }
}
