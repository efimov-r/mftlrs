/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val log = Logger("Properties")

// Раздел «PDF»: страницы и размер листа — PdfRenderer (только память устройства и SAF: ему нужен дескриптор файла);
// защита паролем — он же. Версия — из заголовка, название, автор, программа и даты — из словаря Info: таблица ссылок
// (обычная или сжатая), объект Info по смещению. Info внутри сжатого потока объектов не читается — тогда полей нет
internal object PdfInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val path = file.path
        val pages = readPdfPages(path)
        val metadata = try {
            path.useChannel { readPdfMetadata(it) }
        } catch (e: Exception) {
            log.d(e) { "Не прочитаны сведения PDF ${path.toLogString()}" }
            null
        }

        return buildList {
            if (pages is PdfPages.Opened) {
                addNumber(R.string.file_properties_info_pages, pages.count.toLong())
                pages.pageSizePoints?.let { (width, height) -> this += pageSizeField(width, height) }
            } else if (pages == PdfPages.Password) {
                this += field(
                    R.string.file_properties_pdf_protection,
                    res(R.string.file_properties_pdf_protection_password),
                )
            }
            metadata?.let {
                addText(R.string.file_properties_media_title, it.title)
                addText(R.string.file_properties_info_author, it.author)
                addText(R.string.file_properties_image_software, it.creator ?: it.producer)
                addTime(R.string.file_properties_info_created, it.created)
                addTime(R.string.file_properties_info_modified, it.modified)
                it.version?.let { version -> this += field(R.string.file_properties_apk_version, plain("PDF $version")) }
            }
        }
    }

    private fun pageSizeField(widthPoints: Float, heightPoints: Float): InfoField {
        val widthMillimeters = widthPoints * MILLIMETERS_PER_POINT
        val heightMillimeters = heightPoints * MILLIMETERS_PER_POINT
        val size = res(
            R.string.file_properties_info_size_mm_format,
            widthMillimeters.roundToInt(),
            heightMillimeters.roundToInt(),
        )
        val paper = paperName(widthMillimeters, heightMillimeters)
        return field(
            R.string.file_properties_pdf_page_size,
            if (paper != null) InfoText.Join(listOf(plain(paper), size), InfoSeparator.DOT) else size,
        )
    }

    private fun readPdfPages(path: Path): PdfPages? {
        val descriptor = try {
            when {
                path.isLinuxPath -> ParcelFileDescriptor.open(path.toFile(), ParcelFileDescriptor.MODE_READ_ONLY)
                path.isDocumentPath -> DocumentResolver.openParcelFileDescriptor(path as DocumentResolver.Path, "r")
                else -> return null
            }
        } catch (e: Exception) {
            log.d(e) { "Не открыт PDF ${path.toLogString()}" }
            return null
        }
        return try {
            val renderer = PdfRenderer(descriptor)
            try {
                val size = if (renderer.pageCount > 0) {
                    renderer.openPage(0).let { page ->
                        try {
                            page.width.toFloat() to page.height.toFloat()
                        } finally {
                            page.close()
                        }
                    }
                } else {
                    null
                }
                PdfPages.Opened(renderer.pageCount, size)
            } finally {
                renderer.close()
            }
        } catch (e: SecurityException) {
            PdfPages.Password
        } catch (e: Exception) {
            log.d(e) { "Не прочитаны страницы PDF ${path.toLogString()}" }
            null
        } finally {
            descriptor.close()
        }
    }

    private sealed interface PdfPages {
        class Opened(val count: Int, val pageSizePoints: Pair<Float, Float>?) : PdfPages

        data object Password : PdfPages
    }
}

internal data class PdfMetadata(
    val version: String?,
    val title: String?,
    val author: String?,
    val creator: String?,
    val producer: String?,
    val created: Instant?,
    val modified: Instant?,
)

// Таблица ссылок с конца файла и предыдущие (/Prev); у зашифрованного файла строки Info зашифрованы — только версия
internal fun readPdfMetadata(channel: SeekableByteChannel, zone: ZoneId = ZoneId.systemDefault()): PdfMetadata {
    val size = channel.size()
    val version = pdfVersion(channel.readAt(0, 1024))
    val emptyMetadata = PdfMetadata(version, null, null, null, null, null, null)
    var xrefOffset = pdfStartXref(channel.readAt(max(0, size - TAIL_SIZE), TAIL_SIZE)) ?: return emptyMetadata
    val offsets = mutableMapOf<Int, Long>()
    var info: Int? = null
    var isEncrypted = false
    for (section in 0 until MAX_XREF_SECTIONS) {
        val xref = parsePdfXref(channel.readAt(xrefOffset, XREF_CHUNK_SIZE)) ?: break
        xref.offsets.forEach { (number, offset) -> offsets.putIfAbsent(number, offset) } // новая таблица важнее
        info = info ?: xref.info
        isEncrypted = isEncrypted || xref.isEncrypted
        xrefOffset = xref.previous ?: break
    }
    if (isEncrypted) return emptyMetadata
    val infoOffset = info?.let { offsets[it] } ?: return emptyMetadata
    return parsePdfInfo(channel.readAt(infoOffset, INFO_CHUNK_SIZE), zone).copy(version = version)
}

internal fun pdfVersion(head: ByteArray): String? = PDF_VERSION.find(latin1(head))?.groupValues?.get(1)

internal fun pdfStartXref(tail: ByteArray): Long? {
    val text = latin1(tail)
    val index = text.lastIndexOf("startxref")
    if (index == -1) return null
    return NUMBER.find(text, index + "startxref".length)?.value?.toLongOrNull()
}

internal class PdfXref(val offsets: Map<Int, Long>, val info: Int?, val previous: Long?, val isEncrypted: Boolean)

// Обычная таблица «xref … trailer << … >>» или поток /Type /XRef (сжатый, с предиктором PNG)
internal fun parsePdfXref(chunk: ByteArray): PdfXref? {
    val text = latin1(chunk)
    val start = text.indexOfFirst { !it.isWhitespace() }.takeIf { it != -1 } ?: return null
    return if (text.startsWith("xref", start)) parseClassicXref(text, start + 4) else parseXrefStream(chunk, text)
}

private fun parseClassicXref(text: String, start: Int): PdfXref? {
    val offsets = mutableMapOf<Int, Long>()
    val scanner = PdfScanner(text, start)
    while (true) {
        scanner.skipWhitespace()
        if (text.startsWith("trailer", scanner.position)) break
        val first = scanner.number()?.toInt() ?: return null
        val count = scanner.number()?.toInt() ?: return null
        repeat(count) { index ->
            val offset = scanner.number() ?: return null
            scanner.number() ?: return null // поколение
            scanner.skipWhitespace()
            val type = text.getOrNull(scanner.position) ?: return null
            scanner.position++
            if (type == 'n') offsets[first + index] = offset
        }
    }
    val trailer = text.substring(scanner.position, minOf(text.length, scanner.position + TRAILER_SIZE))
    return PdfXref(
        offsets = offsets,
        info = INFO_REFERENCE.find(trailer)?.groupValues?.get(1)?.toIntOrNull(),
        previous = PREVIOUS.find(trailer)?.groupValues?.get(1)?.toLongOrNull(),
        isEncrypted = trailer.contains("/Encrypt"),
    )
}

private fun parseXrefStream(chunk: ByteArray, text: String): PdfXref? {
    val streamIndex = text.indexOf("stream")
    if (streamIndex == -1) return null
    val dictionary = text.substring(0, streamIndex)
    if (!XREF_TYPE.containsMatchIn(dictionary)) return null
    val widths = XREF_WIDTHS.find(dictionary)?.groupValues?.drop(1)?.map { it.toInt() } ?: return null
    val length = STREAM_LENGTH.find(dictionary)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    var dataStart = streamIndex + "stream".length
    if (text.startsWith("\r\n", dataStart)) dataStart += 2 else if (text.startsWith("\n", dataStart)) dataStart++
    if (dataStart + length > chunk.size) return null
    var data = chunk.copyOfRange(dataStart, dataStart + length)
    if (FLATE_FILTER.containsMatchIn(dictionary)) data = inflate(data) ?: return null
    val rowSize = widths.sum()
    val predictor = PREDICTOR.find(dictionary)?.groupValues?.get(1)?.toIntOrNull() ?: 1
    if (predictor >= 10) {
        val columns = COLUMNS.find(dictionary)?.groupValues?.get(1)?.toIntOrNull() ?: rowSize
        data = unpredictPng(data, columns)
    }
    val size = XREF_SIZE.find(dictionary)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val index = XREF_INDEX.find(dictionary)?.groupValues?.get(1)?.trim()?.split(WHITESPACE)?.map { it.toInt() }
        ?: listOf(0, size)
    val offsets = mutableMapOf<Int, Long>()
    var row = 0
    for (pair in index.chunked(2)) {
        if (pair.size < 2) break
        for (number in pair[0] until pair[0] + pair[1]) {
            val rowStart = row++ * rowSize
            if (rowStart + rowSize > data.size) break
            val type = if (widths[0] == 0) 1L else readBigEndian(data, rowStart, widths[0])
            if (type == 1L) offsets[number] = readBigEndian(data, rowStart + widths[0], widths[1])
        }
    }
    return PdfXref(
        offsets = offsets,
        info = INFO_REFERENCE.find(dictionary)?.groupValues?.get(1)?.toIntOrNull(),
        previous = PREVIOUS.find(dictionary)?.groupValues?.get(1)?.toLongOrNull(),
        isEncrypted = dictionary.contains("/Encrypt"),
    )
}

// Словарь объекта Info: строки (буквальные и шестнадцатеричные) по ключам; ссылки на другие объекты пропускаются
internal fun parsePdfInfo(chunk: ByteArray, zone: ZoneId): PdfMetadata {
    val text = latin1(chunk)
    val start = text.indexOf("<<").takeIf { it != -1 }
        ?: return PdfMetadata(null, null, null, null, null, null, null)
    val end = text.indexOf("endobj", start).takeIf { it != -1 } ?: text.length
    val dictionary = text.substring(start, end)
    fun value(key: String): String? {
        val match = Regex("""/$key(?![A-Za-z0-9])\s*""").find(dictionary) ?: return null
        val position = match.range.last + 1
        val bytes = when (dictionary.getOrNull(position)) {
            '(' -> parseLiteralString(dictionary, position)
            '<' -> if (dictionary.getOrNull(position + 1) == '<') null else parseHexString(dictionary, position)
            else -> null
        } ?: return null
        return decodePdfString(bytes).trim().ifEmpty { null }
    }
    return PdfMetadata(
        version = null,
        title = value("Title"),
        author = value("Author"),
        creator = value("Creator"),
        producer = value("Producer"),
        created = value("CreationDate")?.let { parsePdfDate(it, zone) },
        modified = value("ModDate")?.let { parsePdfDate(it, zone) },
    )
}

// FE FF — UTF-16BE, EF BB BF — UTF-8 (PDF 2.0), иначе PDFDocEncoding — для латиницы совпадает с ISO-8859-1
internal fun decodePdfString(bytes: ByteArray): String =
    when {
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
            String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        else -> String(bytes, Charsets.ISO_8859_1)
    }

// «D:20231201153000+03'00'»; части с конца можно опустить; без смещения — время zone
internal fun parsePdfDate(text: String, zone: ZoneId): Instant? {
    val match = PDF_DATE.find(text.trim()) ?: return null
    val groups = match.groupValues
    fun part(index: Int, default: Int) = groups[index].ifEmpty { null }?.toInt() ?: default
    val dateTime = try {
        LocalDateTime.of(part(1, 0), part(2, 1), part(3, 1), part(4, 0), part(5, 0), part(6, 0))
    } catch (e: Exception) {
        return null
    }
    val offset = when (groups[7]) {
        "Z", "z" -> ZoneOffset.UTC
        "+", "-" -> {
            val seconds = (part(8, 0) * 60 + part(9, 0)) * 60
            ZoneOffset.ofTotalSeconds(if (groups[7] == "-") -seconds else seconds)
        }
        else -> return dateTime.atZone(zone).toInstant()
    }
    return dateTime.toInstant(offset)
}

// Ближайший формат бумаги в любой ориентации, с допуском 2 мм
internal fun paperName(widthMillimeters: Float, heightMillimeters: Float): String? {
    val short = minOf(widthMillimeters, heightMillimeters)
    val long = maxOf(widthMillimeters, heightMillimeters)
    return PAPER_SIZES.entries.firstOrNull { (_, size) ->
        abs(size.first - short) <= PAPER_TOLERANCE && abs(size.second - long) <= PAPER_TOLERANCE
    }?.key
}

private fun parseLiteralString(text: String, start: Int): ByteArray? {
    val output = ByteArrayOutputStream()
    var depth = 0
    var index = start
    while (index < text.length) {
        val char = text[index++]
        when (char) {
            '(' -> {
                if (depth > 0) output.write('('.code)
                depth++
            }
            ')' -> {
                depth--
                if (depth == 0) return output.toByteArray()
                output.write(')'.code)
            }
            '\\' -> {
                val escaped = text.getOrNull(index++) ?: return null
                when (escaped) {
                    'n' -> output.write('\n'.code)
                    'r' -> output.write('\r'.code)
                    't' -> output.write('\t'.code)
                    'b' -> output.write('\b'.code)
                    'f' -> output.write(0x0C)
                    '\r' -> if (text.getOrNull(index) == '\n') index++ // перенос строки — продолжение
                    '\n' -> {}
                    in '0'..'7' -> {
                        var value = escaped - '0'
                        repeat(2) {
                            val digit = text.getOrNull(index)
                            if (digit != null && digit in '0'..'7') {
                                value = value * 8 + (digit - '0')
                                index++
                            }
                        }
                        output.write(value and 0xFF)
                    }
                    else -> output.write(escaped.code and 0xFF)
                }
            }
            else -> output.write(char.code and 0xFF)
        }
    }
    return null
}

private fun parseHexString(text: String, start: Int): ByteArray? {
    val end = text.indexOf('>', start).takeIf { it != -1 } ?: return null
    val digits = text.substring(start + 1, end).filter { it.isLetterOrDigit() }
    val padded = if (digits.length % 2 == 1) digits + "0" else digits
    return try {
        ByteArray(padded.length / 2) { padded.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    } catch (e: NumberFormatException) {
        null
    }
}

private fun inflate(data: ByteArray): ByteArray? {
    val inflater = Inflater()
    return try {
        inflater.setInput(data)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            output.write(buffer, 0, count)
            if (output.size() > MAX_INFLATED_SIZE) return null
        }
        output.toByteArray()
    } catch (e: Exception) {
        null
    } finally {
        inflater.end()
    }
}

// Предиктор PNG: у каждой строки байт фильтра (0 — нет, 1 — Sub, 2 — Up, 3 — Average, 4 — Paeth); байт на пиксель — 1
internal fun unpredictPng(data: ByteArray, columns: Int): ByteArray {
    val output = ByteArrayOutputStream()
    var previous = ByteArray(columns)
    var position = 0
    while (position + columns + 1 <= data.size) {
        val filter = data[position].toInt()
        val row = data.copyOfRange(position + 1, position + 1 + columns)
        for (index in row.indices) {
            val left = if (index > 0) row[index - 1].toInt() and 0xFF else 0
            val up = previous[index].toInt() and 0xFF
            val upLeft = if (index > 0) previous[index - 1].toInt() and 0xFF else 0
            val value = row[index].toInt() and 0xFF
            row[index] = when (filter) {
                1 -> value + left
                2 -> value + up
                3 -> value + (left + up) / 2
                4 -> value + paeth(left, up, upLeft)
                else -> value
            }.toByte()
        }
        output.write(row)
        previous = row
        position += columns + 1
    }
    return output.toByteArray()
}

private fun paeth(left: Int, up: Int, upLeft: Int): Int {
    val estimate = left + up - upLeft
    val leftDistance = abs(estimate - left)
    val upDistance = abs(estimate - up)
    val upLeftDistance = abs(estimate - upLeft)
    return when {
        leftDistance <= upDistance && leftDistance <= upLeftDistance -> left
        upDistance <= upLeftDistance -> up
        else -> upLeft
    }
}

private fun readBigEndian(data: ByteArray, offset: Int, length: Int): Long {
    var value = 0L
    for (index in 0 until length) value = (value shl 8) or (data[offset + index].toLong() and 0xFF)
    return value
}

internal fun latin1(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)

private class PdfScanner(private val text: String, var position: Int) {
    fun skipWhitespace() {
        while (position < text.length && text[position].isWhitespace()) position++
    }

    fun number(): Long? {
        skipWhitespace()
        val start = position
        while (position < text.length && text[position].isDigit()) position++
        return if (position > start) text.substring(start, position).toLongOrNull() else null
    }
}

private const val MILLIMETERS_PER_POINT = 25.4f / 72

private const val TAIL_SIZE = 1024

private const val XREF_CHUNK_SIZE = 1024 * 1024

private const val INFO_CHUNK_SIZE = 16 * 1024

private const val TRAILER_SIZE = 4096

private const val MAX_XREF_SECTIONS = 8

private const val MAX_INFLATED_SIZE = 16 * 1024 * 1024

private const val PAPER_TOLERANCE = 2f

private val PAPER_SIZES = linkedMapOf(
    "A3" to (297f to 420f),
    "A4" to (210f to 297f),
    "A5" to (148f to 210f),
    "A6" to (105f to 148f),
    "B5" to (176f to 250f),
    "Letter" to (215.9f to 279.4f),
    "Legal" to (215.9f to 355.6f),
    "Tabloid" to (279.4f to 431.8f),
)

private val WHITESPACE = Regex("""\s+""")

private val NUMBER = Regex("""\d+""")

private val PDF_VERSION = Regex("""%PDF-(\d\.\d)""")

private val INFO_REFERENCE = Regex("""/Info\s+(\d+)\s+\d+\s+R""")

private val PREVIOUS = Regex("""/Prev\s+(\d+)""")

private val XREF_TYPE = Regex("""/Type\s*/XRef""")

private val XREF_WIDTHS = Regex("""/W\s*\[\s*(\d+)\s+(\d+)\s+(\d+)\s*]""")

private val XREF_INDEX = Regex("""/Index\s*\[([\d\s]+)]""")

private val XREF_SIZE = Regex("""/Size\s+(\d+)""")

private val STREAM_LENGTH = Regex("""/Length\s+(\d+)\b(?!\s+\d+\s+R)""")

private val FLATE_FILTER = Regex("""/Filter\s*(\[\s*)?/FlateDecode""")

private val PREDICTOR = Regex("""/Predictor\s+(\d+)""")

private val COLUMNS = Regex("""/Columns\s+(\d+)""")

private val PDF_DATE = Regex("""^(?:D:)?(\d{4})(\d{2})?(\d{2})?(\d{2})?(\d{2})?(\d{2})?([Zz+\-])?(\d{2})?'?(\d{2})?'?""")
