/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import java8.nio.channels.SeekableByteChannel
import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.linux.isLinuxPath
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.math.min

// Чтение для читателей форматов: начало и куски файла, запись ZIP, XML потоком

// Первые size байт; файл короче — сколько есть
internal fun Path.readHead(size: Int): ByteArray = newInputStream().use { it.readUpTo(size) }

internal fun InputStream.readUpTo(size: Int): ByteArray {
    val buffer = ByteArray(size)
    var total = 0
    while (total < size) {
        val count = read(buffer, total, size - total)
        if (count == -1) break
        total += count
    }
    return if (total == size) buffer else buffer.copyOf(total)
}

// Весь файл, если он не больше limit; больше — IOException: читатель покажет ошибку, а не съест память
internal fun Path.readAllBytesUpTo(limit: Int): ByteArray =
    newInputStream().use { input ->
        val bytes = input.readUpTo(limit + 1)
        if (bytes.size > limit) throw IOException("File is larger than $limit bytes")
        bytes
    }

// Кусок с offset; у конца файла — короче
internal fun SeekableByteChannel.readAt(offset: Long, size: Int): ByteArray {
    position(offset)
    val buffer = ByteBuffer.allocate(size)
    while (buffer.hasRemaining()) {
        if (read(buffer) <= 0) break
    }
    return buffer.array().copyOf(buffer.position())
}

internal inline fun <T> Path.useChannel(block: (SeekableByteChannel) -> T): T = newByteChannel().use(block)

// Первая запись ZIP, имя которой подходит, — потоком. В памяти устройства — ZipFile (оглавление в конце, читается
// только нужное), иначе ZipInputStream по всему файлу до записи. Нет такой записи — null
internal fun <T> Path.useZipEntry(predicate: (String) -> Boolean, block: (InputStream) -> T): T? {
    if (isLinuxPath) {
        val zipFile = try {
            ZipFile(toFile())
        } catch (e: IOException) {
            null
        }
        zipFile?.use {
            val entry = it.entries().asSequence().firstOrNull { entry -> !entry.isDirectory && predicate(entry.name) }
                ?: return null
            return it.getInputStream(entry).use(block)
        }
    }
    ZipInputStream(newInputStream().buffered()).use { input ->
        while (true) {
            val entry = input.nextEntry ?: return null
            if (!entry.isDirectory && predicate(entry.name)) return block(input)
        }
    }
}

// Имена всех записей ZIP — для подсчётов без распаковки
internal fun Path.zipEntryNames(): List<String> {
    if (isLinuxPath) {
        try {
            return ZipFile(toFile()).use { zipFile -> zipFile.entries().asSequence().map { it.name }.toList() }
        } catch (e: IOException) {
            // Нет доступа к файлу напрямую — потоком ниже
        }
    }
    return ZipInputStream(newInputStream().buffered()).use { input ->
        generateSequence { input.nextEntry }.map { it.name }.toList()
    }
}

// XML потоком: внешние сущности выключены. Кодировку из объявления, которую парсер может не знать (windows-1251 у FB2),
// читаем сами
internal fun parseXml(input: InputStream, handler: XmlHandler) {
    val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
    for (feature in DISABLED_XML_FEATURES) {
        try {
            factory.setFeature(feature, false)
        } catch (e: Exception) {
            // Парсер не знает такой возможности — значит, и не делает этого
        }
    }
    val bufferedInput = BufferedInputStream(input)
    bufferedInput.mark(XML_DECLARATION_SIZE)
    val head = String(bufferedInput.readUpTo(XML_DECLARATION_SIZE), Charsets.ISO_8859_1)
    bufferedInput.reset()
    val encoding = XML_ENCODING.find(head)?.groupValues?.get(1)?.lowercase()
    val source = if (encoding != null && encoding !in PARSER_ENCODINGS && Charset.isSupported(encoding)) {
        InputSource(InputStreamReader(bufferedInput, Charset.forName(encoding)))
    } else {
        InputSource(bufferedInput)
    }
    try {
        factory.newSAXParser().parse(source, handler)
    } catch (e: StopXmlException) {
        // Читатель взял всё, что нужно
    }
}

// Обработчик XML: имя элемента — локальное, текст элемента — со всеми вложенными (не длиннее MAX_TEXT_LENGTH), path —
// имена предков. stop() — прервать разбор
internal abstract class XmlHandler : DefaultHandler() {
    private val names = ArrayList<String>()
    private val texts = ArrayList<StringBuilder>()

    protected val path: List<String>
        get() = names

    final override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
        val name = localName?.ifEmpty { null } ?: qName.orEmpty().substringAfter(':')
        onStart(name, attributes)
        names += name
        texts += StringBuilder()
    }

    final override fun characters(ch: CharArray, start: Int, length: Int) {
        val text = texts.lastOrNull() ?: return
        text.append(ch, start, min(length, MAX_TEXT_LENGTH - text.length).coerceAtLeast(0))
    }

    final override fun endElement(uri: String?, localName: String?, qName: String?) {
        val name = names.removeAt(names.size - 1)
        val text = texts.removeAt(texts.size - 1).toString().trim()
        texts.lastOrNull()?.let { parent ->
            if (text.isNotEmpty() && parent.length < MAX_TEXT_LENGTH) {
                if (parent.isNotEmpty()) parent.append(' ')
                parent.append(text.take(MAX_TEXT_LENGTH - parent.length))
            }
        }
        onEnd(name, text)
    }

    // path — предки элемента name, без него самого
    protected open fun onStart(name: String, attributes: Attributes) {}

    protected open fun onEnd(name: String, text: String) {}

    protected fun stop(): Nothing = throw StopXmlException()

    protected fun Attributes.value(localName: String): String? {
        for (index in 0 until length) {
            val name = getLocalName(index)?.ifEmpty { null } ?: getQName(index).orEmpty().substringAfter(':')
            if (name == localName) return getValue(index)
        }
        return null
    }
}

internal class StopXmlException : SAXException()

private const val MAX_TEXT_LENGTH = 4096

private const val XML_DECLARATION_SIZE = 256

private val XML_ENCODING = Regex("""<\?xml[^>]*encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""")

private val PARSER_ENCODINGS = setOf("utf-8", "utf8", "utf-16", "us-ascii", "iso-8859-1")

private val DISABLED_XML_FEATURES = listOf(
    "http://xml.org/sax/features/external-general-entities",
    "http://xml.org/sax/features/external-parameter-entities",
    "http://apache.org/xml/features/nonvalidating/load-external-dtd",
)
