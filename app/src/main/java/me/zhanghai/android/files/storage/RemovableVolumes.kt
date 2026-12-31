/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

// Папку карты памяти и флешки Android называет по UUID файловой системы: 7D88-0C1E (FAT, exFAT), 16 цифр (NTFS), полный
// UUID (ext4, f2fs). Вынули — из списка томов она пропадает, узнать её можно только по имени
private val VOLUME_PATH = Regex(
    "/storage/([0-9A-F]{4}-[0-9A-F]{4}|[0-9A-F]{16}|[0-9A-F]{8}(-[0-9A-F]{4}){3}-[0-9A-F]{12})(/.*)?",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)

// Путь на карте или флешке, которой среди подключённых томов (их папки) нет
internal fun isOnMissingVolume(path: String, mountedVolumes: List<String>): Boolean =
    path.startsWith("/storage/") && VOLUME_PATH.matches(path) &&
        mountedVolumes.none { path == it || path.startsWith("$it/") }
