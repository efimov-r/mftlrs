/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.provider.common.newInputStream
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

// Раздел «Текст»: весь файл за один проход — кодировка (BOM, правильный ли UTF-8), строки, слова, символы, перевод
// строк. Отмена — между кусками
internal object TextInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val context = currentCoroutineContext()
        val stats = file.path.newInputStream().use { input -> textStats(input) { context.ensureActive() } }

        return buildList {
            this += field(
                R.string.file_properties_info_encoding,
                when (stats.encoding) {
                    TextEncoding.UTF8 -> plain("UTF-8")
                    TextEncoding.UTF8_BOM -> plain("UTF-8 (BOM)")
                    TextEncoding.UTF16_LE -> plain("UTF-16 LE")
                    TextEncoding.UTF16_BE -> plain("UTF-16 BE")
                    TextEncoding.NOT_UTF8 -> res(R.string.file_properties_info_not_utf8)
                },
            )
            addNumber(R.string.file_properties_info_lines, stats.lines)
            addNumber(R.string.file_properties_info_words, stats.words)
            addNumber(R.string.file_properties_info_characters, stats.characters)
            stats.lineEndings?.let {
                this += field(
                    R.string.file_properties_info_line_endings,
                    when (it) {
                        LineEndings.LF -> plain("LF")
                        LineEndings.CRLF -> plain("CRLF")
                        LineEndings.CR -> plain("CR")
                        LineEndings.MIXED -> res(R.string.file_properties_info_mixed)
                    },
                )
            }
        }
    }
}

internal enum class TextEncoding { UTF8, UTF8_BOM, UTF16_LE, UTF16_BE, NOT_UTF8 }

internal enum class LineEndings { LF, CRLF, CR, MIXED }

// lineEndings — null, если переводов строк нет
internal data class TextStats(
    val encoding: TextEncoding,
    val lines: Long,
    val words: Long,
    val characters: Long,
    val lineEndings: LineEndings?,
)

// Кодировка — по BOM, иначе UTF-8 с проверкой последовательностей; неправильный UTF-8 считается с заменой символов.
// Символы — кодовые точки (пара суррогатов — один), слово — между пробельными символами, строка без перевода в конце
// тоже строка. checkCancel — между кусками
internal fun textStats(input: InputStream, checkCancel: () -> Unit = {}): TextStats {
    val bufferedInput = BufferedInputStream(input)
    bufferedInput.mark(3)
    val bom = bufferedInput.readUpTo(3)
    bufferedInput.reset()
    val bomEncoding = when {
        bom.size >= 3 && bom[0] == 0xEF.toByte() && bom[1] == 0xBB.toByte() && bom[2] == 0xBF.toByte() ->
            TextEncoding.UTF8_BOM
        bom.size >= 2 && bom[0] == 0xFF.toByte() && bom[1] == 0xFE.toByte() -> TextEncoding.UTF16_LE
        bom.size >= 2 && bom[0] == 0xFE.toByte() && bom[1] == 0xFF.toByte() -> TextEncoding.UTF16_BE
        else -> null
    }
    val validator = if (bomEncoding == null) Utf8ValidatingInputStream(bufferedInput) else null
    val charset: Charset = when (bomEncoding) {
        TextEncoding.UTF16_LE -> Charsets.UTF_16LE
        TextEncoding.UTF16_BE -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }
    if (bomEncoding != null) bufferedInput.skip(if (bomEncoding == TextEncoding.UTF8_BOM) 3 else 2)
    val decoder = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    val reader = InputStreamReader(validator ?: bufferedInput, decoder)

    var characters = 0L
    var words = 0L
    var lineBreaks = 0L
    var lf = 0L
    var crlf = 0L
    var cr = 0L
    var isInWord = false
    var lastChar: Char? = null
    var isPendingCr = false
    val buffer = CharArray(BUFFER_SIZE)
    while (true) {
        checkCancel()
        val count = reader.read(buffer)
        if (count == -1) break
        for (index in 0 until count) {
            val char = buffer[index]
            if (!char.isLowSurrogate()) characters++
            if (isPendingCr) {
                isPendingCr = false
                if (char == '\n') {
                    crlf++
                    lineBreaks++
                    lastChar = char
                    continue
                }
                cr++
                lineBreaks++
            }
            when (char) {
                '\r' -> isPendingCr = true
                '\n' -> {
                    lf++
                    lineBreaks++
                }
            }
            val isWhitespace = char.isWhitespace()
            if (!isWhitespace && !isInWord) words++
            isInWord = !isWhitespace
            lastChar = char
        }
    }
    if (isPendingCr) {
        cr++
        lineBreaks++
    }
    val lines = lineBreaks + if (lastChar != null && lastChar != '\n' && lastChar != '\r') 1 else 0
    val endingKinds = listOf(lf, crlf, cr).count { it > 0 }
    val lineEndings = when {
        endingKinds == 0 -> null
        endingKinds > 1 -> LineEndings.MIXED
        lf > 0 -> LineEndings.LF
        crlf > 0 -> LineEndings.CRLF
        else -> LineEndings.CR
    }
    val encoding = bomEncoding ?: if (validator!!.isValid) TextEncoding.UTF8 else TextEncoding.NOT_UTF8
    return TextStats(encoding, lines, words, characters, lineEndings)
}

// Проверяет, что прошедшие байты — правильный UTF-8 (без лишних продолжений, обрезанных и слишком длинных
// последовательностей)
private class Utf8ValidatingInputStream(input: InputStream) : FilterInputStream(input) {
    var isValid = true
        private set

    private var remaining = 0

    override fun read(): Int {
        val byte = super.read()
        if (byte == -1) {
            if (remaining > 0) isValid = false
        } else {
            check(byte)
        }
        return byte
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = super.read(b, off, len)
        if (count == -1) {
            if (remaining > 0) isValid = false
        } else {
            for (index in off until off + count) check(b[index].toInt() and 0xFF)
        }
        return count
    }

    private fun check(byte: Int) {
        if (!isValid) return
        if (remaining > 0) {
            if (byte and 0xC0 != 0x80) isValid = false
            remaining--
            return
        }
        remaining = when {
            byte < 0x80 -> 0
            byte in 0xC2..0xDF -> 1
            byte in 0xE0..0xEF -> 2
            byte in 0xF0..0xF4 -> 3
            else -> {
                isValid = false
                0
            }
        }
    }
}

private const val BUFFER_SIZE = 16 * 1024
