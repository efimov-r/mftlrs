/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.Deflater

class PdfInfoTest {
    @Test
    fun versionAndStartXref() {
        assertEquals("1.7", pdfVersion("%PDF-1.7\n%âãÏÓ".toByteArray(Charsets.ISO_8859_1)))
        assertEquals(1234L, pdfStartXref("endobj\nstartxref\n1234\n%%EOF\n".toByteArray()))
        assertNull(pdfStartXref("no xref".toByteArray()))
    }

    @Test
    fun classicXrefAndInfo() {
        val (bytes, _) = classicPdf("(Report \\(final\\)) /Author <FEFF0410043D044F>")
        val metadata = readPdfMetadata(ByteArrayChannel(bytes), ZoneOffset.UTC)
        assertEquals("1.4", metadata.version)
        assertEquals("Report (final)", metadata.title)
        assertEquals("Аня", metadata.author)
        assertEquals(Instant.parse("2023-12-01T12:30:00Z"), metadata.created)
    }

    @Test
    fun encryptedFileHasOnlyVersion() {
        val (bytes, _) = classicPdf("(Secret)", trailerExtra = "/Encrypt 9 0 R")
        val metadata = readPdfMetadata(ByteArrayChannel(bytes), ZoneOffset.UTC)
        assertEquals("1.4", metadata.version)
        assertNull(metadata.title)
    }

    @Test
    fun xrefStreamWithPngUpPredictor() {
        // Объект 1 — Info по смещению 9; строки по 4 байта: тип, смещение (2 байта), поколение
        val rows = listOf(byteArrayOf(0, 0, 0, 0), byteArrayOf(1, 0, 9, 0))
        val predicted = ByteArrayOutputStream()
        var previous = ByteArray(4)
        for (row in rows) {
            predicted.write(2)
            predicted.write(ByteArray(4) { ((row[it] - previous[it]) and 0xFF).toByte() })
            previous = row
        }
        val compressed = deflate(predicted.toByteArray())
        val dictionary = "1 0 obj\n<< /Type /XRef /Size 2 /W [1 2 1] /Info 1 0 R /Filter /FlateDecode " +
            "/DecodeParms << /Predictor 12 /Columns 4 >> /Length ${compressed.size} >>\nstream\n"
        val xref = parsePdfXref(dictionary.toByteArray(Charsets.ISO_8859_1) + compressed + "\nendstream".toByteArray())!!
        assertEquals(mapOf(1 to 9L), xref.offsets)
        assertEquals(1, xref.info)
    }

    @Test
    fun literalStringEscapesAndDates() {
        val info = "1 0 obj\n<< /Title (a\\nb\\101\\\\) /CreationDate (D:2024) /ModDate (D:20240102030405+03'00') >>\nendobj"
        val metadata = parsePdfInfo(info.toByteArray(Charsets.ISO_8859_1), ZoneOffset.UTC)
        assertEquals("a\nbA\\", metadata.title)
        assertEquals(Instant.parse("2024-01-01T00:00:00Z"), metadata.created)
        assertEquals(Instant.parse("2024-01-02T00:04:05Z"), metadata.modified)
    }

    @Test
    fun paperSizes() {
        assertEquals("A4", paperName(210f, 297f))
        assertEquals("A4", paperName(297.5f, 210.4f))
        assertEquals("Letter", paperName(215.9f, 279.4f))
        assertNull(paperName(100f, 100f))
    }

    // Объект 1 — Info, обычная таблица ссылок; возвращает байты и смещение Info
    private fun classicPdf(title: String, trailerExtra: String = ""): Pair<ByteArray, Int> {
        val header = "%PDF-1.4\n"
        val info = "1 0 obj\n<< /Title $title /CreationDate (D:20231201123000Z) >>\nendobj\n"
        val infoOffset = header.length
        val xrefOffset = infoOffset + info.length
        val xref = "xref\n0 2\n0000000000 65535 f \n${infoOffset.toString().padStart(10, '0')} 00000 n \n" +
            "trailer\n<< /Size 2 /Info 1 0 R $trailerExtra >>\nstartxref\n$xrefOffset\n%%EOF\n"
        return (header + info + xref).toByteArray(Charsets.ISO_8859_1) to infoOffset
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(data)
        deflater.finish()
        val buffer = ByteArray(1024)
        val size = deflater.deflate(buffer)
        deflater.end()
        return buffer.copyOf(size)
    }
}
