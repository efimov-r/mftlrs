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
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.coroutines.runInterruptible
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.readFileContent
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.compose.MftlrsExpandableRow
import me.zhanghai.android.files.ui.compose.MftlrsStatefulContent
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberIsMftlrsPageTransitionFinished
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.util.ParcelableParceler
import java.util.Locale

// Разрешения из APK поверх «Свойств» (был PermissionListDialogFragment, потом диалог): каждое — сворачиваемая строка
// с названием (без названия в системе — имя), раскрытое — имя с копированием и описание. Без деления на «опасные» и
// прочие. В поле страницы — путь и число для заголовка, список APK читает сам (без подписей — быстрее раздела APK),
// после сдвига страницы
@Parcelize
internal data class PermissionListPage(
    val apkPath: @WriteWith<ParcelableParceler> Path,
    val count: Int,
) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight =
        mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    @Composable
    override fun title(): String =
        pluralStringResource(R.plurals.file_properties_apk_requested_permissions_positive_format, count, count)

    @Composable
    override fun MftlrsPageScope.Content() {
        val isListShown = rememberIsMftlrsPageTransitionFinished()
        val stateful = if (isListShown) {
            rememberMftlrsLoad("permissions", Unit) {
                readFileContent(apkPath, isOpenedBySystem = true) {
                    runInterruptible { readRequestedPermissions(apkPath) }
                }
            }
        } else {
            null
        }
        var expandedNames by rememberMftlrsPageState("expanded") { emptySet<String>() }

        MftlrsChildPageContent(isScrollable = false) {
            MftlrsStatefulContent(stateful, isEmpty = { it.isEmpty() }, isDeferred = !isListShown) { permissions ->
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
