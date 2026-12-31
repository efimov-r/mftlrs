/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.permission

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java8.nio.file.AccessMode
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.provider.common.PosixFileAttributes
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixPrincipal
import me.zhanghai.android.files.provider.common.checkAccess
import me.zhanghai.android.files.provider.common.toInt
import me.zhanghai.android.files.provider.common.toModeString
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.util.valueCompat

fun isPermissionSectionAvailable(file: FileItem): Boolean {
    val attributes = file.attributes
    return attributes is PosixFileAttributes && (attributes.owner() != null || attributes.group() != null
        || attributes.mode() != null || attributes.seLinuxContext() != null)
}

// Раздел «Права» (была вкладка, FilePropertiesPermissionTabFragment) — по файлу общих полей; нажатие на строку —
// страница изменения сбоку (по файлу, который сейчас в «Свойствах»), только если изменить можно (permissionChanges);
// контекста SELinux без root нет вовсе. Под режимом — он же словами; последней строкой — что может с файлом сам mftlrs
// (проверка в фоне)
@Composable
internal fun FilePropertiesPermissionSection(file: FileItem, openPage: (MftlrsPage) -> Unit) {
    val attributes = file.attributes as? PosixFileAttributes ?: return
    val closedFolderAccess by Settings.CLOSED_FOLDER_ACCESS.observeAsState(Settings.CLOSED_FOLDER_ACCESS.valueCompat)
    val place = remember(file.path) { file.path.permissionPlace }
    // file.attributes у рабочей ссылки — атрибуты цели, по ним ссылку не узнать
    val changes = permissionChanges(place, closedFolderAccess, file.attributesNoFollowLinks.isSymbolicLink)

    Column {
        val owner = attributes.owner()
        FilePropertyItem(
            stringResource(R.string.file_properties_permission_owner),
            principalText(owner),
            onClick = owner?.let { principalPage(file, PrincipalType.OWNER, changes.principal) }
                ?.let { page -> { openPage(page) } },
        )
        val group = attributes.group()
        FilePropertyItem(
            stringResource(R.string.file_properties_permission_group),
            principalText(group),
            onClick = group?.let { principalPage(file, PrincipalType.GROUP, changes.principal) }
                ?.let { page -> { openPage(page) } },
        )
        val mode = attributes.mode()
        FilePropertyItem(
            label = stringResource(R.string.file_properties_permission_mode),
            text = if (mode != null) {
                stringResource(R.string.file_properties_permission_mode_format, mode.toModeString(), mode.toInt())
            } else {
                stringResource(R.string.unknown)
            },
            supportingText = mode?.let { modeWordsText(it, attributes.isDirectory) },
            onClick = if (mode != null && changes.isModeChangeable) {
                { openPage(SetModePage(file)) }
            } else {
                null
            },
        )
        attributes.seLinuxContext()?.takeIf { changes.isSeLinuxContextChangeable }?.let { context ->
            FilePropertyItem(
                stringResource(R.string.file_properties_permission_selinux_context),
                if (context.isNotEmpty()) context.toString() else stringResource(R.string.empty_placeholder),
            ) { openPage(SetSeLinuxContextPage(file)) }
        }
        AccessItem(file.path)
    }
}

private fun principalPage(file: FileItem, type: PrincipalType, choice: PrincipalChoice): MftlrsPage? =
    when (choice) {
        PrincipalChoice.NONE -> null
        PrincipalChoice.LIST -> SetPrincipalPage(file, type)
        PrincipalChoice.NUMBER -> SetPrincipalIdPage(file, type)
    }

// «Доступ для mftlrs: чтение и запись» — как ответит система на попытку, с учётом root, если он включён. Строка — сразу,
// пока идёт проверка (на сервере — секунды), на месте значения заготовка
@Composable
private fun AccessItem(path: Path) {
    val access by produceState<FileAccess?>(null, path) {
        value = withContext(Dispatchers.IO) {
            FileAccess(canRead = path.canAccess(AccessMode.READ), canWrite = path.canAccess(AccessMode.WRITE))
        }
    }
    FilePropertyItem(
        label = stringResource(R.string.file_properties_permission_access_format, stringResource(R.string.app_name)),
        text = access?.let {
            stringResource(
                when {
                    it.canRead && it.canWrite -> R.string.file_properties_permission_access_read_write
                    it.canRead -> R.string.file_properties_permission_access_read_only
                    it.canWrite -> R.string.file_properties_permission_access_write_only
                    else -> R.string.file_properties_permission_access_none
                }
            )
        },
        skeletonWidth = ACCESS_SKELETON_WIDTH,
    )
}

// Как «Чтение и запись»
private val ACCESS_SKELETON_WIDTH = 120.dp

private class FileAccess(val canRead: Boolean, val canWrite: Boolean)

private fun Path.canAccess(mode: AccessMode): Boolean =
    try {
        checkAccess(mode)
        true
    } catch (e: Exception) {
        false
    }

// «Владелец: чтение, запись», «Группа: чтение», «Другие: нет» — по строке; особые биты — последней строкой. У папки
// «выполнение» — «поиск», как в окне режима
@Composable
private fun modeWordsText(mode: Set<PosixFileModeBit>, isDirectory: Boolean): String {
    val locale = LocalConfiguration.current.locales[0]
    val separator = stringResource(R.string.file_list_subtitle_separator)
    val bitNames = stringArrayResource(
        if (isDirectory) {
            R.array.file_properties_permission_set_mode_normal_mode_bits_directory
        } else {
            R.array.file_properties_permission_set_mode_normal_mode_bits_file
        }
    ).map { name -> name.replaceFirstChar { it.lowercase(locale) } }
    val none = stringResource(R.string.file_properties_permission_mode_words_none)
    val classes = listOf(
        stringResource(R.string.file_properties_permission_owner) to
            listOf(PosixFileModeBit.OWNER_READ, PosixFileModeBit.OWNER_WRITE, PosixFileModeBit.OWNER_EXECUTE),
        stringResource(R.string.file_properties_permission_group) to
            listOf(PosixFileModeBit.GROUP_READ, PosixFileModeBit.GROUP_WRITE, PosixFileModeBit.GROUP_EXECUTE),
        stringResource(R.string.file_properties_permission_set_mode_others) to
            listOf(PosixFileModeBit.OTHERS_READ, PosixFileModeBit.OTHERS_WRITE, PosixFileModeBit.OTHERS_EXECUTE),
    )
    val lines = classes.map { (className, bits) ->
        val granted = bits.indices.filter { bits[it] in mode }.map { bitNames[it] }
        stringResource(
            R.string.file_properties_permission_mode_words_line_format,
            className,
            granted.joinToString(separator).ifEmpty { none },
        )
    }.toMutableList()
    val specialNames = stringArrayResource(R.array.file_properties_permission_set_mode_special_mode_bits)
    val specialBits = listOf(PosixFileModeBit.SET_USER_ID, PosixFileModeBit.SET_GROUP_ID, PosixFileModeBit.STICKY)
    val special = specialBits.indices.filter { specialBits[it] in mode }.map { specialNames[it] }
    if (special.isNotEmpty()) {
        lines += stringResource(
            R.string.file_properties_permission_mode_words_line_format,
            stringResource(R.string.file_properties_permission_set_mode_special),
            special.joinToString(separator),
        )
    }
    return lines.joinToString("\n")
}

@Composable
private fun principalText(principal: PosixPrincipal?): String {
    if (principal == null) return stringResource(R.string.unknown)
    val name = principal.name ?: return principal.id.toString()
    return stringResource(R.string.file_properties_permission_principal_format, name, principal.id)
}
