/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive.archiver

import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.PosixFileMode
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.util.asFileName
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.min

// Оглавление архива: записи, как прочитаны, с именами байтами. Кодировка имён известна — в архиве она указана или все
// имена читаются как UTF-8. Нет — имена в выбранной кодировке даёт listing(); другая кодировка — другое listing() тех же
// записей, архив заново не читается.
// utf8Names — у неизвестной: имена, у которых UTF-8 всё-таки указана (readZipUtf8Names); null — кодировка известна
internal class ArchiveContent(
    private val rootPath: Path,
    entries: List<ReadArchive.RawEntry>,
    private val utf8Names: Set<ByteString>?,
) {
    // Имена, о кодировке которых ничего не известно
    private val unknownNames: List<ByteString> = if (utf8Names != null) {
        entries.map { it.name }.filter { !it.isAscii() && it.zipNameKey() !in utf8Names }
    } else {
        emptyList()
    }

    val isCharsetKnown: Boolean
        get() = unknownNames.isEmpty()

    // Известна — listing() одно, записи после него не нужны
    private var entries: List<ReadArchive.RawEntry>? = entries
    private val listings = mutableMapOf<Charset, ArchiveListing>()

    fun autoCharset(languages: List<Locale>): Charset = autoArchiveCharset(languages, unknownNames)

    fun listing(charset: Charset): ArchiveListing {
        listings[charset]?.let { return it }
        val listing = createListing(checkNotNull(entries), charset)
        listings[charset] = listing
        if (isCharsetKnown) entries = null
        return listing
    }

    // Остальные забыть; понадобятся — listing() составит заново
    fun retainListings(charsets: List<Charset>) {
        listings.keys.retainAll(charsets.toSet())
    }

    // Путь из списка в кодировке from — с именами в кодировке to; такого в списке не было — null
    fun translatePath(path: Path, from: Charset, to: Charset): Path? {
        val index = listing(from).paths.indexOfFirst { it != null && it.startsWith(path) }
        if (index == -1) return null
        val newPath = listing(to).paths[index] ?: return null
        val nameCount = path.nameCount
        return when {
            nameCount == 0 -> rootPath
            nameCount <= newPath.nameCount -> rootPath.resolve(newPath.subpath(0, nameCount))
            else -> null
        }
    }

    // Имена для примера, байтами: сначала из папки directory, длинные раньше — по коротким кодировку не узнать
    fun sampleNames(directory: Path, charset: Charset, count: Int): List<ByteString> {
        val unknownNames = unknownNames.toSet()
        val paths = listing(charset).paths
        return checkNotNull(entries).withIndex()
            .filter { (_, entry) -> entry.name in unknownNames }
            .map { (index, entry) -> entry.name.lastNonAsciiSegment() to (paths[index]?.parent == directory) }
            .distinctBy { (name, _) -> name }
            .sortedWith(
                compareByDescending<Pair<ByteString, Boolean>> { (_, isInDirectory) -> isInDirectory }
                    .thenByDescending { (name, _) -> min(name.count { it < 0 }, SAMPLE_NAME_LENGTH) }
            )
            .take(count)
            .map { (name, _) -> name }
    }

    private fun createListing(rawEntries: List<ReadArchive.RawEntry>, charset: Charset): ArchiveListing {
        val names = rawEntries.map { it.name.decode(it, charset) }
        val paths = Array(rawEntries.size) { entryPath(names[it], rawEntries[it].isDirectory) }
        val originalPaths by lazy { paths.filterNotNullTo(mutableSetOf()) }
        val directories = mutableSetOf<Path>()
        for ((index, rawEntry) in rawEntries.withIndex()) {
            var directory = if (rawEntry.isDirectory) paths[index] else paths[index]?.parent
            while (directory != null && directories.add(directory)) directory = directory.parent
        }

        val entries = mutableMapOf<Path, ReadArchive.Entry>()
        val numberedPaths = mutableMapOf<ByteString, Path>()
        val nextNumbers = mutableMapOf<Path, Int>()
        for ((index, rawEntry) in rawEntries.withIndex()) {
            val path = paths[index] ?: continue
            var name = names[index]
            var entryPath = path
            if (!rawEntry.isDirectory) {
                val numberedPath = numberedPaths[rawEntry.name]
                if (numberedPath != null) {
                    paths[index] = numberedPath
                    continue
                }
                // Разные имена стали одинаковыми (все неверные байты — «�») — файл не теряем, а нумеруем, как при
                // копировании. Папки с одинаковыми именами сливаются
                val existing = entries[path]
                if (path in directories || existing != null && existing.rawName != rawEntry.name) {
                    entryPath = numberPath(path, nextNumbers) { it in entries || it in directories || it in originalPaths }
                    name = entryPath.toString()
                    numberedPaths[rawEntry.name] = entryPath
                    paths[index] = entryPath
                }
            }
            entries.getOrPut(entryPath) { rawEntry.toEntry(name) { it.decode(rawEntry, charset) } }
        }
        entries.getOrPut(rootPath) { createDirectoryEntry("") }
        val tree = createTree(entries)
        return ArchiveListing(entries, tree, if (isCharsetKnown) emptyList() else paths.asList())
    }

    private fun ByteString.decode(entry: ReadArchive.RawEntry, charset: Charset): String =
        toString(if (utf8Names != null && entry.name.zipNameKey() in utf8Names) Charsets.UTF_8 else charset)

    // null — записи нет места в дереве
    private fun entryPath(name: String, isDirectory: Boolean): Path? {
        val path = rootPath.resolve(name)
        if (!path.isAbsolute) throw AssertionError("Path must be absolute: $path")
        if (path.nameCount == 0) return path.takeIf { isDirectory }
        // «..» не должны вывести из архива (path traversal), а корнем путь не становится
        return path.normalize().takeIf { it.nameCount > 0 }
    }

    private fun numberPath(path: Path, nextNumbers: MutableMap<Path, Int>, isTaken: (Path) -> Boolean): Path {
        val name = path.fileName.toString()
        val baseName = name.asFileName().baseName
        var number = nextNumbers[path] ?: 1
        while (true) {
            val numberedPath = path.resolveSibling("$baseName ($number)${name.substring(baseName.length)}")
            number++
            if (!isTaken(numberedPath)) {
                nextNumbers[path] = number
                return numberedPath
            }
        }
    }

    // Содержимое папок; папки, которых в архиве нет своей записью, добавляются в entries
    private fun createTree(entries: MutableMap<Path, ReadArchive.Entry>): Map<Path, List<Path>> {
        val tree = mutableMapOf<Path, MutableList<Path>>(rootPath to mutableListOf())
        for (entryPath in entries.keys.toList()) {
            var path = entryPath
            while (true) {
                val parentPath = path.parent ?: break
                if (entries.getValue(path).isDirectory) tree.getOrPut(path) { mutableListOf() }
                tree.getOrPut(parentPath) { mutableListOf() }.add(path)
                if (parentPath in entries) break
                entries[parentPath] = createDirectoryEntry(parentPath.toString())
                path = parentPath
            }
        }
        return tree
    }

    private fun createDirectoryEntry(name: String): ReadArchive.Entry {
        require(!name.endsWith("/")) { "name $name should not end with a slash" }
        return ReadArchive.Entry(
            name, false, null, null, null, PosixFileType.DIRECTORY, 0, null, null, PosixFileMode.DIRECTORY_DEFAULT, null
        )
    }

    companion object {
        private const val SAMPLE_NAME_LENGTH = 6 // столько букв вне ASCII хватает, чтобы узнать слово
    }
}

// Записи и содержимое папок по путям. paths — путь каждой записи архива по порядку (null — записи нет в списке); у
// известной кодировки не нужны и пусты
internal class ArchiveListing(
    val entries: Map<Path, ReadArchive.Entry>,
    val tree: Map<Path, List<Path>>,
    val paths: List<Path?>,
)

// Последняя часть пути с буквами вне ASCII: у «Отчёты/1.txt» — «Отчёты»
private fun ByteString.lastNonAsciiSegment(): ByteString {
    val slash = '/'.code.toByte()
    var end = length
    while (end > 0) {
        val start = lastIndexOf(slash, end - 1) + 1
        val segment = substring(start, end)
        if (!segment.isAscii()) return segment
        end = start - 1
    }
    return this
}

private inline fun ByteString.count(predicate: (Byte) -> Boolean): Int = borrowBytes().count(predicate)
