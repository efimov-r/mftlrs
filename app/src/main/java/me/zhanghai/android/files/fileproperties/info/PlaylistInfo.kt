/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.net.URLDecoder

// Раздел «Плейлист»: M3U и M3U8 — строки без «#», PLS — FileN=…; ссылки на интернет отдельно; у плейлиста в памяти
// устройства — сколько файлов не найдено (путь от папки плейлиста или абсолютный, проверяется не больше MAX_CHECKS)
internal object PlaylistInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val context = currentCoroutineContext()
        val path = file.path
        val isPls = file.extension.lowercase().substringAfterLast('.') == "pls"
        val entries = path.newInputStream().bufferedReader().useLines { playlistEntries(it, isPls) }
        val urls = entries.count { isUrl(it) }
        val localEntries = entries.filterNot { isUrl(it) }
        val directory = path.parent
        val notFound = if (path.isLinuxPath && directory != null) {
            localEntries.take(MAX_CHECKS).count { entry ->
                context.ensureActive()
                val localPath = entry.removePrefix("file://").let { if (it != entry) URLDecoder.decode(it, "UTF-8") else it }
                try {
                    !directory.resolve(localPath.replace('\\', '/')).exists()
                } catch (e: Exception) {
                    true
                }
            }
        } else {
            null
        }

        return buildList {
            addNumber(R.string.file_properties_info_entries, entries.size.toLong())
            if (urls > 0) addNumber(R.string.file_properties_info_urls, urls.toLong())
            if (notFound != null && notFound > 0) addNumber(R.string.file_properties_info_not_found, notFound.toLong())
        }
    }

    private fun isUrl(entry: String): Boolean = "://" in entry && !entry.startsWith("file://", true)
}

internal fun playlistEntries(lines: Sequence<String>, isPls: Boolean): List<String> =
    lines.map { it.trim().removePrefix("﻿") }
        .mapNotNull { line ->
            if (isPls) {
                PLS_ENTRY.matchEntire(line)?.groupValues?.get(1)?.trim()
            } else {
                line.takeIf { it.isNotEmpty() && !it.startsWith("#") }
            }
        }
        .filter { it.isNotEmpty() }
        .toList()

private val PLS_ENTRY = Regex("""(?i)File\d+\s*=(.*)""")

private const val MAX_CHECKS = 2000
