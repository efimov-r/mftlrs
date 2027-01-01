/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.BitSet

// Кодировка текста: что в файле, что в поле редактора. Не угадывается: метка в начале файла или UTF-8, остальное выбирает
// человек

private const val BOM = "\uFEFF"
private const val REPLACEMENT = '\uFFFD' // «�» вместо байтов, которых в кодировке нет

private val UTF_16_CHARSETS = listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)
private val UTF_32_CHARSETS = listOf(Charsets.UTF_32LE, Charsets.UTF_32BE)

// UTF-32 — раньше UTF-16: метка UTF-32LE начинается так же, как у UTF-16LE
private val BOM_CHARSETS = listOf(Charsets.UTF_8) + UTF_32_CHARSETS + UTF_16_CHARSETS

// hasBom — в начале файла метка порядка байтов: в тексте её нет, при записи она возвращается
internal data class TextFileEncoding(val charset: Charset, val hasBom: Boolean = false) {
    // Откроется в ней само, выбирать не придётся
    val isDetected: Boolean
        get() = hasBom || charset == Charsets.UTF_8
}

// Как прочитан текст в поле: в чём и с каким вопросом он запишется
internal data class TextReading(
    val encoding: TextFileEncoding = TextFileEncoding(Charsets.UTF_8),
    val isChosen: Boolean = false, // кодировку выбрал человек
    val hasBadBytes: Boolean = false, // часть файла в ней не читается, в тексте вместо неё «�»
) {
    // Правки поверх «�» испортили бы файл: сначала пусть выберут кодировку
    val needsEncoding: Boolean
        get() = hasBadBytes && !isChosen
}

internal class DecodedText(val text: String, val reading: TextReading)

// chosen — кодировку выбрал человек, null — по метке, без неё — UTF-8
internal fun decodeText(bytes: ByteArray, chosen: Charset?): DecodedText {
    val bomCharset = BOM_CHARSETS.find { bytes.startsWith(BOM.toByteArray(it)) }
    val charset = when (chosen) {
        null -> bomCharset ?: Charsets.UTF_8
        // Порядок байтов — по метке. Сами UTF-16 и UTF-32 при записи добавили бы свою
        Charsets.UTF_16 -> bomCharset?.takeIf { it in UTF_16_CHARSETS } ?: Charsets.UTF_16BE
        Charsets.UTF_32 -> bomCharset?.takeIf { it in UTF_32_CHARSETS } ?: Charsets.UTF_32BE
        else -> chosen
    }
    val hasBom = charset == bomCharset
    val start = if (hasBom) BOM.toByteArray(charset).size else 0
    val length = bytes.size - start

    val text = decodeOrNull(ByteBuffer.wrap(bytes, start, length), charset)
    val reading = TextReading(
        encoding = TextFileEncoding(charset, hasBom),
        isChosen = chosen != null,
        hasBadBytes = text == null,
    )
    return DecodedText(text ?: String(bytes, start, length, charset), reading)
}

internal fun encodeText(text: String, encoding: TextFileEncoding): ByteArray =
    (if (encoding.hasBom) BOM + text else text).toByteArray(encoding.charset)

// «Сохранить в другой кодировке»: прежняя — как была; UTF-16 и UTF-32 — с меткой, без неё файл потом не узнать
internal fun TextFileEncoding.changedTo(charset: Charset): TextFileEncoding =
    when (charset) {
        this.charset -> this
        Charsets.UTF_16 -> TextFileEncoding(Charsets.UTF_16BE, hasBom = true)
        Charsets.UTF_32 -> TextFileEncoding(Charsets.UTF_32BE, hasBom = true)
        else -> TextFileEncoding(charset, hasBom = charset in UTF_16_CHARSETS || charset in UTF_32_CHARSETS)
    }

// Знаки, которых в кодировке нет: вместо них записался бы «?». Каждый один раз, по порядку. «�» не в счёт: это и так
// замена
internal fun missingCharacters(text: String, charset: Charset): List<String> {
    if (charset.isUnicode) return emptyList()

    val encoder = charset.newEncoder()
    val seen = BitSet()
    val missing = mutableListOf<String>()
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        index += Character.charCount(codePoint)
        if (seen[codePoint]) continue
        seen.set(codePoint)
        val character = String(Character.toChars(codePoint))
        if (codePoint != REPLACEMENT.code && !encoder.canEncode(character)) missing += character
    }
    return missing
}

// Пример для списка кодировок — строка файла в каждой из них: первая, где есть что-то кроме ASCII (по остальным кодировки
// не различить), а таких нет — первая непустая
internal class EncodingSample(private val bytes: ByteArray) {
    private val start: Int

    init {
        val bomSize = BOM_CHARSETS.map { BOM.toByteArray(it) }.find { bytes.startsWith(it) }?.size ?: 0
        val indices = bomSize until bytes.size
        val letter = indices.find { bytes[it] < 0 } ?: indices.find { bytes[it] > ' '.code } ?: bomSize
        val lineStart = (letter downTo bomSize + 1).find { bytes[it - 1] == '\n'.code.toByte() } ?: bomSize
        start = maxOf(lineStart, letter - BYTES_BEFORE_LETTER)
    }

    fun decode(charset: Charset): String {
        val unitSize = when {
            charset.name().startsWith("UTF-16") -> 2
            charset.name().startsWith("UTF-32") -> 4
            else -> 1
        }
        val from = start - start % unitSize
        val text = String(bytes, from, minOf(bytes.size - from, SAMPLE_BYTES), charset)
        return text.removePrefix(BOM)
            .trimStart() // у UTF-16 — и конец прошлой строки
            .lineSequence().first()
            .take(SAMPLE_CHARACTERS)
            .replace('\t', ' ')
            .map { if (it.isISOControl()) REPLACEMENT else it }
            .joinToString("")
    }
}

private const val BYTES_BEFORE_LETTER = 20
private const val SAMPLE_CHARACTERS = 80
private const val SAMPLE_BYTES = SAMPLE_CHARACTERS * 4 // знак — до 4 байтов: обрезанный посередине в пример не попадёт

private val Charset.isUnicode: Boolean
    get() = name().startsWith("UTF-")

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

private fun decodeOrNull(bytes: ByteBuffer, charset: Charset): String? =
    try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(bytes)
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }
