/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.permission

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.provider.common.PosixFileAttributes
import me.zhanghai.android.files.provider.common.PosixPrincipal
import me.zhanghai.android.files.provider.common.toInt
import me.zhanghai.android.files.provider.common.toModeString
import me.zhanghai.android.files.ui.page.MftlrsPage

fun isPermissionSectionAvailable(file: FileItem): Boolean {
    val attributes = file.attributes
    return attributes is PosixFileAttributes && (attributes.owner() != null || attributes.group() != null
        || attributes.mode() != null || attributes.seLinuxContext() != null)
}

// Раздел «Права» (была вкладка, FilePropertiesPermissionTabFragment) — по файлу общих полей; нажатие на строку —
// страница изменения сбоку (по файлу, который сейчас в «Свойствах»)
@Composable
internal fun FilePropertiesPermissionSection(file: FileItem, openPage: (MftlrsPage) -> Unit) {
    val attributes = file.attributes as? PosixFileAttributes ?: return

    Column {
        val owner = attributes.owner()
        FilePropertyItem(
            stringResource(R.string.file_properties_permission_owner),
            principalText(owner),
            onClick = owner?.let { { openPage(SetPrincipalPage(file, PrincipalType.OWNER)) } },
        )
        val group = attributes.group()
        FilePropertyItem(
            stringResource(R.string.file_properties_permission_group),
            principalText(group),
            onClick = group?.let { { openPage(SetPrincipalPage(file, PrincipalType.GROUP)) } },
        )
        val mode = attributes.mode()
        FilePropertyItem(
            stringResource(R.string.file_properties_permission_mode),
            if (mode != null) {
                stringResource(R.string.file_properties_permission_mode_format, mode.toModeString(), mode.toInt())
            } else {
                stringResource(R.string.unknown)
            },
            onClick = if (mode != null && !attributes.isSymbolicLink) {
                { openPage(SetModePage(file)) }
            } else {
                null
            },
        )
        attributes.seLinuxContext()?.let { context ->
            FilePropertyItem(
                stringResource(R.string.file_properties_permission_selinux_context),
                if (context.isNotEmpty()) context.toString() else stringResource(R.string.empty_placeholder),
            ) { openPage(SetSeLinuxContextPage(file)) }
        }
    }
}

@Composable
private fun principalText(principal: PosixPrincipal?): String {
    if (principal == null) return stringResource(R.string.unknown)
    val name = principal.name ?: return principal.id.toString()
    return stringResource(R.string.file_properties_permission_principal_format, name, principal.id)
}
