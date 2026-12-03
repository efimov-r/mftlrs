/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.provider.common.newInputStream
import org.xml.sax.Attributes
import java.io.InputStream

// Раздел «Книга»: EPUB — META-INF/container.xml указывает на OPF с метаданными; FB2 — description/title-info и
// publish-info (разбор останавливается после description: дальше текст и картинки); FB2 в ZIP — первый .fb2
internal object BookInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val path = file.path
        val metadata = when (file.extension.lowercase().substringAfterLast('.')) {
            "epub" -> {
                val opfPath = path.useZipEntry({ it == "META-INF/container.xml" }) { parseEpubContainer(it) }
                opfPath?.let { opf -> path.useZipEntry({ it == opf }) { parseOpf(it) } }
            }
            "fb2" -> path.newInputStream().use { parseFb2(it) }
            else -> path.useZipEntry({ it.lowercase().endsWith(".fb2") }) { parseFb2(it) }
        } ?: BookMetadata()

        return buildList {
            addText(R.string.file_properties_media_title, metadata.title)
            if (metadata.authors.isNotEmpty()) {
                addText(R.string.file_properties_info_author, metadata.authors.joinToString(", "))
            }
            metadata.series?.let { series ->
                val number = metadata.seriesNumber
                this += field(
                    R.string.file_properties_info_series,
                    if (number != null) res(R.string.file_properties_info_series_number_format, series, number) else plain(series),
                    copyText = series,
                )
            }
            if (metadata.genres.isNotEmpty()) {
                addText(R.string.file_properties_audio_genre, metadata.genres.joinToString(", "), isCopyable = false)
            }
            metadata.language?.let { this += field(R.string.file_properties_info_language, InfoText.Language(it)) }
            addText(R.string.file_properties_info_publisher, metadata.publisher)
            addText(R.string.file_properties_info_date, metadata.date, isCopyable = false)
            metadata.isbn?.let { this += InfoField(plain("ISBN"), plain(it), copyText = it) }
            addText(R.string.file_properties_image_description, metadata.description?.take(MAX_DESCRIPTION_LENGTH))
        }
    }
}

internal data class BookMetadata(
    val title: String? = null,
    val authors: List<String> = emptyList(),
    val series: String? = null,
    val seriesNumber: String? = null,
    val genres: List<String> = emptyList(),
    val language: String? = null,
    val publisher: String? = null,
    val date: String? = null,
    val isbn: String? = null,
    val description: String? = null,
)

internal fun parseEpubContainer(input: InputStream): String? {
    var path: String? = null
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            if (name == "rootfile" && path == null) path = attributes.value("full-path")
        }
    })
    return path
}

// OPF: dc:* в metadata; серия — calibre:series или EPUB 3 belongs-to-collection; ISBN — идентификатор со схемой ISBN,
// «urn:isbn:» или 10 и 13 цифр
internal fun parseOpf(input: InputStream): BookMetadata {
    var metadata = BookMetadata()
    val authors = mutableListOf<String>()
    var identifierScheme: String? = null
    var metaProperty: String? = null
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            when (name) {
                "identifier" -> identifierScheme = attributes.value("scheme")
                "meta" -> {
                    metaProperty = attributes.value("property")
                    val content = attributes.value("content")
                    when (attributes.value("name")) {
                        "calibre:series" -> metadata = metadata.copy(series = content)
                        "calibre:series_index" -> metadata = metadata.copy(seriesNumber = content?.removeSuffix(".0"))
                    }
                }
            }
        }

        override fun onEnd(name: String, text: String) {
            if ("metadata" !in path || text.isEmpty()) return
            metadata = when (name) {
                "title" -> if (metadata.title == null) metadata.copy(title = text) else metadata
                "creator" -> {
                    authors += text
                    metadata
                }
                "language" -> metadata.copy(language = metadata.language ?: text)
                "publisher" -> metadata.copy(publisher = metadata.publisher ?: text)
                "date" -> metadata.copy(date = metadata.date ?: text.take(10))
                "identifier" -> metadata.copy(isbn = metadata.isbn ?: isbn(text, identifierScheme))
                "description" -> metadata.copy(description = metadata.description ?: stripTags(text))
                "meta" -> when (metaProperty) {
                    "belongs-to-collection" -> metadata.copy(series = metadata.series ?: text)
                    "group-position" -> metadata.copy(seriesNumber = metadata.seriesNumber ?: text)
                    else -> metadata
                }
                else -> metadata
            }
        }
    })
    return metadata.copy(authors = authors)
}

// FB2: из title-info — название, авторы, жанры, язык, серия, аннотация, дата написания; из publish-info — издатель,
// год издания (важнее даты написания), ISBN
internal fun parseFb2(input: InputStream): BookMetadata {
    var metadata = BookMetadata()
    val authors = mutableListOf<String>()
    val genres = mutableListOf<String>()
    val authorParts = mutableMapOf<String, String>()
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            if (name == "sequence" && path.lastOrNull() == "title-info" && metadata.series == null) {
                metadata = metadata.copy(series = attributes.value("name"), seriesNumber = attributes.value("number"))
            }
        }

        override fun onEnd(name: String, text: String) {
            if (name == "description") stop()
            val isTitleInfo = "title-info" in path
            when {
                isTitleInfo && path.lastOrNull() == "author" && name in AUTHOR_PARTS -> authorParts[name] = text
                isTitleInfo && name == "author" -> {
                    val fullName = listOfNotNull(authorParts["first-name"], authorParts["middle-name"], authorParts["last-name"])
                        .filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { authorParts["nickname"] }
                    fullName?.let { authors += it }
                    authorParts.clear()
                }
                isTitleInfo && name == "book-title" -> metadata = metadata.copy(title = text.ifEmpty { null })
                isTitleInfo && name == "genre" && text.isNotEmpty() -> genres += text
                isTitleInfo && name == "lang" -> metadata = metadata.copy(language = text.ifEmpty { null })
                isTitleInfo && name == "annotation" -> metadata = metadata.copy(description = text.ifEmpty { null })
                isTitleInfo && name == "date" -> metadata = metadata.copy(date = metadata.date ?: text.ifEmpty { null })
                "publish-info" in path && name == "publisher" -> metadata = metadata.copy(publisher = text.ifEmpty { null })
                "publish-info" in path && name == "year" -> metadata = metadata.copy(date = text.ifEmpty { null })
                "publish-info" in path && name == "isbn" -> metadata = metadata.copy(isbn = text.ifEmpty { null })
            }
        }
    })
    return metadata.copy(authors = authors, genres = genres)
}

private fun isbn(text: String, scheme: String?): String? {
    val value = text.trim().removePrefix("urn:isbn:").removePrefix("URN:ISBN:")
    val digits = value.filter { it.isDigit() || it == 'X' || it == 'x' }
    val looksLikeIsbn = (digits.length == 10 || digits.length == 13) && value.all { it.isDigit() || it in "-– Xx" }
    return if (scheme.equals("ISBN", true) || text.trim().startsWith("urn:isbn:", true) || looksLikeIsbn) value else null
}

private fun stripTags(text: String): String = text.replace(TAG, " ").replace(SPACES, " ").trim()

private val AUTHOR_PARTS = setOf("first-name", "middle-name", "last-name", "nickname")

private val TAG = Regex("""<[^>]*>""")

private val SPACES = Regex("""\s+""")

private const val MAX_DESCRIPTION_LENGTH = 1000
