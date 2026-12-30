/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive

import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.ByteString
import java.io.IOException
import java.nio.charset.Charset

// Кодировка имён архива, в котором она не указана
internal class ArchiveNameEncoding(
    val choice: String?, // выбрана для этого архива; null — по умолчанию
    val autoCharset: Charset, // что даёт «Авто»
    val sampleNames: List<ByteString>, // имена для примера, байтами
)

// Папка архива, в котором не указано, в какой кодировке имена. Архив ещё не прочитан — false
internal val Path.isArchiveNameEncodingUnknown: Boolean
    get() = this is ArchivePath && fileSystem.isNameEncodingUnknown

// Читает архив, если он ещё не прочитан; null — кодировка известна
@Throws(IOException::class)
internal fun Path.readArchiveNameEncoding(sampleCount: Int): ArchiveNameEncoding? =
    (this as? ArchivePath)?.fileSystem?.readNameEncoding(this, sampleCount)

// Путь в архиве, взятый до смены кодировки имён, — с нынешними именами; остальные пути — как есть. Ждёт, если архив в
// это время читается
internal fun Path.toCurrentArchivePath(): Path = if (this is ArchivePath) fileSystem.toCurrentPath(this) else this
