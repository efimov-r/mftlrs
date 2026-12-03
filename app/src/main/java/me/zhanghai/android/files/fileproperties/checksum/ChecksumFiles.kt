/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.checksum

// Файлы контрольных сумм рядом с файлом: какие имена искать и как разобрать строки. Без Android — проверяется
// unit-тестами; поиск на диске — FilePropertiesChecksumViewModel

// isSingleFile — файл сумм на один файл («name.sha256»): в нём может быть только хеш, без имени
internal data class ChecksumFileName(val name: String, val isSingleFile: Boolean)

internal data class ExpectedChecksum(val algorithm: ChecksumAlgorithm, val checksum: String)

// Сначала файлы на один файл, потом списки; ищутся в этом порядке, берётся первый, где есть сумма этого файла
internal fun checksumFileNames(fileName: String): List<ChecksumFileName> =
    SINGLE_FILE_EXTENSIONS.map { ChecksumFileName(fileName + it, true) } +
        LIST_FILE_NAMES.map { ChecksumFileName(it, false) }

// Строки: GNU «<хеш>  имя» и «<хеш> *имя», BSD «SHA256 (имя) = <хеш>», в файле на один файл — и голый хеш. Алгоритм —
// по названию в BSD, иначе по длине хеша. В списке имя должно совпасть с именем файла (без папок), в файле на один
// файл достаточно совпадения последней части пути, а если строка с хешем одна — и без имени
internal fun parseChecksumFile(content: String, fileName: String, isSingleFile: Boolean): ExpectedChecksum? {
    val entries = content.removePrefix("﻿").lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith('#') }
        .mapNotNull { parseChecksumLine(it) }
        .toList()

    entries.firstOrNull { (name, _) ->
        val normalizedName = name?.removePrefix("./")
        normalizedName == fileName || isSingleFile && normalizedName?.substringAfterLast('/') == fileName
    }?.let { return it.second }
    if (isSingleFile && entries.size == 1) return entries.single().second
    return null
}

// Имя (null — голый хеш) и сумма; строка не про сумму — null
private fun parseChecksumLine(line: String): Pair<String?, ExpectedChecksum>? {
    BSD_LINE.matchEntire(line)?.let { match ->
        val algorithm = BSD_ALGORITHMS[match.groupValues[1].uppercase().replace("-", "")] ?: return null
        val checksum = match.groupValues[3]
        if (algorithmOfLength(checksum.length) != algorithm) return null
        return match.groupValues[2] to ExpectedChecksum(algorithm, checksum.lowercase())
    }
    GNU_LINE.matchEntire(line)?.let { match ->
        val checksum = match.groupValues[1]
        val algorithm = algorithmOfLength(checksum.length) ?: return null
        return match.groupValues[2] to ExpectedChecksum(algorithm, checksum.lowercase())
    }
    BARE_LINE.matchEntire(line)?.let { match ->
        val algorithm = algorithmOfLength(line.length) ?: return null
        return null to ExpectedChecksum(algorithm, match.value.lowercase())
    }
    return null
}

private fun algorithmOfLength(length: Int): ChecksumAlgorithm? =
    when (length) {
        32 -> ChecksumAlgorithm.MD5
        40 -> ChecksumAlgorithm.SHA1
        64 -> ChecksumAlgorithm.SHA256
        128 -> ChecksumAlgorithm.SHA512
        else -> null
    }

private val SINGLE_FILE_EXTENSIONS = listOf(
    ".sha256", ".sha256sum", ".sha512", ".sha512sum", ".sha1", ".sha1sum", ".md5", ".md5sum",
)

private val LIST_FILE_NAMES = listOf(
    "SHA256SUMS", "SHA512SUMS", "SHA1SUMS", "MD5SUMS", "sha256sums.txt", "sha512sums.txt", "sha1sums.txt",
    "md5sums.txt", "checksums.txt", "CHECKSUMS",
)

private val BSD_ALGORITHMS = mapOf(
    "MD5" to ChecksumAlgorithm.MD5,
    "SHA1" to ChecksumAlgorithm.SHA1,
    "SHA256" to ChecksumAlgorithm.SHA256,
    "SHA512" to ChecksumAlgorithm.SHA512,
)

private val BSD_LINE = Regex("""^([A-Za-z0-9-]+)\s*\((.*)\)\s*=\s*([0-9A-Fa-f]+)$""")

// Между хешем и именем — пробел и признак режима (пробел или «*»), у некоторых программ — один пробел. Обратная косая
// в начале — признак экранированного имени у GNU; само имя не разэкранируем, такое редко
private val GNU_LINE = Regex("""^\\?([0-9A-Fa-f]+)(?: [ *]| )(.+)$""")

private val BARE_LINE = Regex("""^[0-9A-Fa-f]+$""")
