/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.util.toHexString
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant

// Раздел «Торрент»: bencode — имя, размер и число файлов (v1: length или files, v2: file tree), размер куска, трекер,
// закрытый, дата, программа, комментарий; хеш раздачи — SHA-1 словаря info (v1) или SHA-256 (v2), magnet со всеми
internal object TorrentInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val torrent = parseTorrent(file.path.readAllBytesUpTo(MAX_TORRENT_SIZE)) ?: return emptyList()

        return buildList {
            addText(R.string.file_properties_basic_name, torrent.name)
            torrent.size?.let { this += field(R.string.file_properties_basic_size, InfoText.Size(it)) }
            addNumber(R.string.file_properties_info_files, torrent.fileCount?.toLong())
            torrent.pieceLength?.let { this += field(R.string.file_properties_info_piece_size, InfoText.Size(it)) }
            torrent.trackers.firstOrNull()?.let { tracker ->
                val others = torrent.trackers.size - 1
                this += field(
                    R.string.file_properties_info_tracker,
                    if (others > 0) res(R.string.file_properties_info_tracker_more_format, tracker, others) else plain(tracker),
                    copyText = tracker,
                )
            }
            if (torrent.isPrivate) this += field(R.string.file_properties_info_private, res(R.string.file_properties_info_yes))
            addTime(R.string.file_properties_info_created, torrent.created)
            addText(R.string.file_properties_image_software, torrent.createdBy, isCopyable = false)
            addText(R.string.file_properties_info_comment, torrent.comment)
            torrent.infoHashV1?.let { this += InfoField(plain("Info hash"), plain(it), copyText = it, isMonospace = true) }
            torrent.infoHashV2?.let {
                this += InfoField(plain("Info hash v2"), plain(it), copyText = it, isMonospace = true)
            }
            torrent.magnet?.let { this += InfoField(plain("Magnet"), plain(it), copyText = it) }
        }
    }
}

internal data class TorrentMetadata(
    val name: String?,
    val size: Long?,
    val fileCount: Int?,
    val pieceLength: Long?,
    val trackers: List<String>,
    val isPrivate: Boolean,
    val created: Instant?,
    val createdBy: String?,
    val comment: String?,
    val infoHashV1: String?,
    val infoHashV2: String?,
) {
    val magnet: String?
        get() {
            if (infoHashV1 == null && infoHashV2 == null) return null
            val parts = buildList {
                infoHashV1?.let { add("xt=urn:btih:$it") }
                infoHashV2?.let { add("xt=urn:btmh:1220$it") }
                name?.let { add("dn=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20")) }
            }
            return "magnet:?" + parts.joinToString("&")
        }
}

internal fun parseTorrent(bytes: ByteArray): TorrentMetadata? {
    val parser = BencodeParser(bytes)
    val root = try {
        parser.parse() as? Map<*, *>
    } catch (e: Exception) {
        null
    } ?: return null
    val info = root["info"] as? Map<*, *> ?: return null
    val infoRange = parser.infoRange ?: return null
    val infoBytes = bytes.copyOfRange(infoRange.first, infoRange.last + 1)
    val isV2 = (info["meta version"] as? Long) == 2L
    val hasV1 = info["pieces"] != null

    var size: Long? = null
    var fileCount: Int? = null
    when {
        info["length"] is Long -> {
            size = info["length"] as Long
            fileCount = 1
        }
        info["files"] is List<*> -> {
            val files = (info["files"] as List<*>).filterIsInstance<Map<*, *>>()
            size = files.sumOf { (it["length"] as? Long) ?: 0L }
            fileCount = files.size
        }
        info["file tree"] is Map<*, *> -> {
            val totals = longArrayOf(0, 0)
            sumFileTree(info["file tree"] as Map<*, *>, totals)
            size = totals[0]
            fileCount = totals[1].toInt()
        }
    }
    val announceList = (root["announce-list"] as? List<*>).orEmpty()
        .flatMap { (it as? List<*>).orEmpty() }.mapNotNull { it.asText() }
    val trackers = (listOfNotNull(root["announce"].asText()) + announceList).distinct()
    return TorrentMetadata(
        name = (info["name.utf-8"] ?: info["name"]).asText(),
        size = size,
        fileCount = fileCount,
        pieceLength = info["piece length"] as? Long,
        trackers = trackers,
        isPrivate = (info["private"] as? Long) == 1L,
        created = (root["creation date"] as? Long)?.let { Instant.ofEpochSecond(it) },
        createdBy = root["created by"].asText(),
        comment = (root["comment.utf-8"] ?: root["comment"]).asText(),
        infoHashV1 = if (hasV1 || !isV2) MessageDigest.getInstance("SHA-1").digest(infoBytes).toHexString() else null,
        infoHashV2 = if (isV2) MessageDigest.getInstance("SHA-256").digest(infoBytes).toHexString() else null,
    )
}

// v2: дерево — словари по именам, у файла ключ "" с length
private fun sumFileTree(tree: Map<*, *>, totals: LongArray) {
    for ((key, value) in tree) {
        val node = value as? Map<*, *> ?: continue
        if (key is ByteArrayKey && key.text.isEmpty()) {
            totals[0] += (node["length"] as? Long) ?: 0
            totals[1]++
        } else {
            sumFileTree(node, totals)
        }
    }
}

private fun Any?.asText(): String? = (this as? ByteArray)?.toString(Charsets.UTF_8)?.trim()?.ifEmpty { null }

// Ключи словаря — строки UTF-8, кроме дерева файлов v2, где ключи — имена; для простоты обычные ключи — String, а
// ByteArrayKey — только для пустого ключа "" (файл в дереве)
private class ByteArrayKey(val text: String)

// Bencode: i…e — Long, N:… — ByteArray, l…e — List, d…e — Map. infoRange — байты значения "info" верхнего словаря
private class BencodeParser(private val bytes: ByteArray) {
    private var position = 0
    var infoRange: IntRange? = null
        private set

    fun parse(): Any = parseValue(depth = 0)

    private fun parseValue(depth: Int): Any {
        if (depth > MAX_DEPTH) throw IllegalStateException("Too deep")
        return when (bytes[position].toInt().toChar()) {
            'i' -> {
                position++
                val end = indexOf('e')
                String(bytes, position, end - position, Charsets.US_ASCII).toLong().also { position = end + 1 }
            }
            'l' -> {
                position++
                buildList {
                    while (bytes[position].toInt().toChar() != 'e') add(parseValue(depth + 1))
                    position++
                }
            }
            'd' -> {
                position++
                val map = LinkedHashMap<Any, Any>()
                while (bytes[position].toInt().toChar() != 'e') {
                    val key = (parseValue(depth + 1) as ByteArray).toString(Charsets.UTF_8)
                    val valueStart = position
                    val value = parseValue(depth + 1)
                    if (depth == 0 && key == "info") infoRange = valueStart until position
                    map[if (key.isEmpty()) ByteArrayKey(key) else key] = value
                }
                position++
                map
            }
            in '0'..'9' -> {
                val colon = indexOf(':')
                val length = String(bytes, position, colon - position, Charsets.US_ASCII).toInt()
                position = colon + 1
                bytes.copyOfRange(position, position + length).also { position += length }
            }
            else -> throw IllegalStateException("Unexpected byte at $position")
        }
    }

    private fun indexOf(char: Char): Int {
        var index = position
        while (bytes[index].toInt().toChar() != char) index++
        return index
    }
}

private const val MAX_TORRENT_SIZE = 16 * 1024 * 1024

private const val MAX_DEPTH = 64
