/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

// Документы Office и ODF, книги EPUB и FB2
class DocumentInfoTest {
    @Test
    fun ooxmlCoreAndApp() {
        val core = """<?xml version="1.0"?><cp:coreProperties xmlns:cp="c" xmlns:dc="d" xmlns:dcterms="t">
            <dc:title>Report</dc:title><dc:creator>Ann</dc:creator><cp:lastModifiedBy>Bob</cp:lastModifiedBy>
            <dcterms:created>2023-05-01T10:00:00Z</dcterms:created></cp:coreProperties>"""
        val metadata = parseOoxmlCore(core.byteInputStream(), ZoneOffset.UTC)
        assertEquals("Report", metadata.title)
        assertEquals("Ann", metadata.author)
        assertEquals("Bob", metadata.lastModifiedBy)
        assertEquals(Instant.parse("2023-05-01T10:00:00Z"), metadata.created)
        val app = parseOoxmlApp(
            "<Properties><Application>Microsoft Office Word</Application><Pages>3</Pages><Words>120</Words></Properties>"
                .byteInputStream()
        )
        assertEquals("Microsoft Office Word", app.application)
        assertEquals(3L, app.pages)
        assertNull(app.slides)
    }

    @Test
    fun xlsxSheets() {
        val workbook = "<workbook><sheets><sheet name=\"A\"/><sheet name=\"B\"/></sheets></workbook>"
        assertEquals(2L, countXlsxSheets(workbook.byteInputStream()))
    }

    @Test
    fun odfMeta() {
        val meta = """<office:document-meta xmlns:office="o" xmlns:meta="m" xmlns:dc="d"><office:meta>
            <meta:generator>LibreOffice/7.5.4.2${'$'}Windows_X86_64 LibreOffice_project/abc</meta:generator>
            <meta:initial-creator>Ann</meta:initial-creator><dc:creator>Bob</dc:creator>
            <meta:creation-date>2023-05-01T10:00:00</meta:creation-date>
            <meta:document-statistic meta:page-count="2" meta:word-count="500"/></office:meta></office:document-meta>"""
        val metadata = parseOdfMeta(meta.byteInputStream(), ZoneOffset.UTC)
        assertEquals("LibreOffice 7.5.4.2", metadata.application)
        assertEquals("Ann", metadata.author)
        assertEquals("Bob", metadata.lastModifiedBy)
        assertEquals(Instant.parse("2023-05-01T10:00:00Z"), metadata.created)
        assertEquals(2L, metadata.pages)
        assertEquals(500L, metadata.words)
    }

    @Test
    fun epubContainerAndOpf() {
        val container = """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
        assertEquals("OEBPS/content.opf", parseEpubContainer(container.byteInputStream()))
        val opf = """<package xmlns:dc="d" xmlns:opf="o"><metadata><dc:title>Book</dc:title>
            <dc:creator>Ann</dc:creator><dc:creator>Bob</dc:creator><dc:language>ru</dc:language>
            <dc:identifier opf:scheme="ISBN">978-5-17-000000-1</dc:identifier><dc:date>2020-05-01T00:00:00</dc:date>
            <meta name="calibre:series" content="Saga"/><meta name="calibre:series_index" content="2.0"/>
            <dc:description>&lt;p&gt;About&lt;/p&gt;</dc:description></metadata></package>"""
        val book = parseOpf(opf.byteInputStream())
        assertEquals("Book", book.title)
        assertEquals(listOf("Ann", "Bob"), book.authors)
        assertEquals("ru", book.language)
        assertEquals("978-5-17-000000-1", book.isbn)
        assertEquals("2020-05-01", book.date)
        assertEquals("Saga", book.series)
        assertEquals("2", book.seriesNumber)
        assertEquals("About", book.description)
    }

    @Test
    fun fb2InWindows1251() {
        val fb2 = """<?xml version="1.0" encoding="windows-1251"?><FictionBook><description><title-info>
            <genre>sf</genre><author><first-name>Иван</first-name><last-name>Петров</last-name></author>
            <book-title>Книга</book-title><annotation><p>О книге</p></annotation><date>2019</date><lang>ru</lang>
            <sequence name="Цикл" number="3"/></title-info><document-info><author><nickname>Bot</nickname></author>
            <date>2024</date></document-info></description><body><p>Текст</p></body></FictionBook>"""
        val book = parseFb2(fb2.toByteArray(charset("windows-1251")).inputStream())
        assertEquals("Книга", book.title)
        assertEquals(listOf("Иван Петров"), book.authors)
        assertEquals(listOf("sf"), book.genres)
        assertEquals("О книге", book.description)
        assertEquals("Цикл", book.series)
        assertEquals("3", book.seriesNumber)
        assertEquals("2019", book.date) // дата написания, не дата файла из document-info
        val published = fb2.replace("</description>", "<publish-info><year>2021</year></publish-info></description>")
        assertEquals("2021", parseFb2(published.toByteArray(charset("windows-1251")).inputStream()).date)
    }
}
