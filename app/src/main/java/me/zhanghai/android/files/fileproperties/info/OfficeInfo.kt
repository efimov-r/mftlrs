/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import org.xml.sax.Attributes
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

// Раздел «Документ»: DOCX, XLSX, PPTX — docProps/core.xml и app.xml (у таблиц листы — xl/workbook.xml); ODT, ODS,
// ODP — meta.xml. Даты — из самого документа, а не файла
internal object OfficeInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val path = file.path
        val isOpenDocument = file.extension.lowercase().substringAfterLast('.').startsWith("o")
        val metadata = if (isOpenDocument) {
            path.useZipEntry({ it == "meta.xml" }) { parseOdfMeta(it) } ?: OfficeMetadata()
        } else {
            val core = path.useZipEntry({ it == "docProps/core.xml" }) { parseOoxmlCore(it) } ?: OfficeMetadata()
            val app = path.useZipEntry({ it == "docProps/app.xml" }) { parseOoxmlApp(it) } ?: OfficeMetadata()
            val sheets = path.useZipEntry({ it == "xl/workbook.xml" }) { countXlsxSheets(it) }
            core.copy(application = app.application, pages = app.pages, words = app.words, slides = app.slides, sheets = sheets)
        }

        return buildList {
            addText(R.string.file_properties_media_title, metadata.title)
            addText(R.string.file_properties_info_author, metadata.author)
            addText(R.string.file_properties_info_last_modified_by, metadata.lastModifiedBy)
            addTime(R.string.file_properties_info_created, metadata.created)
            addTime(R.string.file_properties_info_modified, metadata.modified)
            addText(R.string.file_properties_image_software, metadata.application, isCopyable = false)
            addNumber(R.string.file_properties_info_pages, metadata.pages)
            addNumber(R.string.file_properties_info_words, metadata.words)
            addNumber(R.string.file_properties_info_sheets, metadata.sheets)
            addNumber(R.string.file_properties_info_slides, metadata.slides)
            addNumber(R.string.file_properties_info_tables, metadata.tables)
            addNumber(R.string.file_properties_info_images, metadata.images)
        }
    }
}

internal data class OfficeMetadata(
    val title: String? = null,
    val author: String? = null,
    val lastModifiedBy: String? = null,
    val created: Instant? = null,
    val modified: Instant? = null,
    val application: String? = null,
    val pages: Long? = null,
    val words: Long? = null,
    val sheets: Long? = null,
    val slides: Long? = null,
    val tables: Long? = null,
    val images: Long? = null,
)

// docProps/core.xml: dc:title, dc:creator, cp:lastModifiedBy, dcterms:created, dcterms:modified
internal fun parseOoxmlCore(input: InputStream, zone: ZoneId = ZoneId.systemDefault()): OfficeMetadata {
    val texts = collectTexts(input, setOf("title", "creator", "lastModifiedBy", "created", "modified"))
    return OfficeMetadata(
        title = texts["title"],
        author = texts["creator"],
        lastModifiedBy = texts["lastModifiedBy"],
        created = texts["created"]?.let { parseIsoDateTime(it, zone) },
        modified = texts["modified"]?.let { parseIsoDateTime(it, zone) },
    )
}

// docProps/app.xml: Application, Pages, Words, Slides
internal fun parseOoxmlApp(input: InputStream): OfficeMetadata {
    val texts = collectTexts(input, setOf("Application", "Pages", "Words", "Slides"))
    return OfficeMetadata(
        application = texts["Application"],
        pages = texts["Pages"]?.toLongOrNull(),
        words = texts["Words"]?.toLongOrNull(),
        slides = texts["Slides"]?.toLongOrNull()?.takeIf { it > 0 },
    )
}

internal fun countXlsxSheets(input: InputStream): Long {
    var count = 0L
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            if (name == "sheet" && path.lastOrNull() == "sheets") count++
        }
    })
    return count
}

// meta.xml: dc:title, meta:initial-creator, dc:creator (кто правил последним), meta:creation-date, dc:date,
// meta:generator («LibreOffice/7.5.4.2$Windows…» — до «$»), meta:document-statistic с числами в атрибутах
internal fun parseOdfMeta(input: InputStream, zone: ZoneId = ZoneId.systemDefault()): OfficeMetadata {
    val texts = mutableMapOf<String, String>()
    val statistics = mutableMapOf<String, Long>()
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            if (name != "document-statistic") return
            for (key in listOf("page-count", "word-count", "table-count", "image-count")) {
                attributes.value(key)?.toLongOrNull()?.let { statistics[key] = it }
            }
        }

        override fun onEnd(name: String, text: String) {
            if (name in ODF_META_NAMES && text.isNotEmpty()) texts.putIfAbsent(name, text)
        }
    })
    return OfficeMetadata(
        title = texts["title"],
        author = texts["initial-creator"],
        lastModifiedBy = texts["creator"],
        created = texts["creation-date"]?.let { parseIsoDateTime(it, zone) },
        modified = texts["date"]?.let { parseIsoDateTime(it, zone) },
        application = texts["generator"]?.substringBefore('$')?.replace('/', ' '),
        pages = statistics["page-count"],
        words = statistics["word-count"],
        tables = statistics["table-count"],
        images = statistics["image-count"],
    )
}

// Первый непустой текст элементов с этими локальными именами
internal fun collectTexts(input: InputStream, names: Set<String>): Map<String, String> {
    val texts = mutableMapOf<String, String>()
    parseXml(input, object : XmlHandler() {
        override fun onEnd(name: String, text: String) {
            if (name in names && text.isNotEmpty()) texts.putIfAbsent(name, text)
        }
    })
    return texts
}

// ISO 8601: с зоной или без (тогда zone); только дата — полночь
internal fun parseIsoDateTime(text: String, zone: ZoneId): Instant? {
    val value = text.trim()
    return try {
        OffsetDateTime.parse(value).toInstant()
    } catch (e: Exception) {
        try {
            LocalDateTime.parse(value).atZone(zone).toInstant()
        } catch (e: Exception) {
            try {
                java.time.LocalDate.parse(value.take(10)).atStartOfDay(zone).toInstant()
            } catch (e: Exception) {
                null
            }
        }
    }
}

private val ODF_META_NAMES = setOf("title", "initial-creator", "creator", "creation-date", "date", "generator")
