/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive.archiver

import me.zhanghai.android.files.provider.common.ByteString
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

// Кодировка имён архива, в котором она не указана: старый ZIP, TAR, RAR4. Такие имена — в кодировке системы, где архив
// создан: DOS (OEM) или Windows (ANSI), своей у каждого языка

// «Авто» по языкам телефона: первый язык не на латинице (у русского — кириллица), таких нет — первый на латинице. Из его
// DOS и Windows — та, в которой больше букв этого языка; поровну — DOS: так пишет Проводник Windows
internal fun autoArchiveCharset(languages: List<Locale>, names: List<ByteString>): Charset {
    val sample = names.asSequence().filter { !it.isAscii() }.take(AUTO_SAMPLE_SIZE).toList()
    // Почти все имена — UTF-8, одно испорчено (обрезано посреди буквы): из-за него остальные не портить
    val utf8 = StrictDecoder(Charsets.UTF_8)
    if (sample.count { utf8.decodeOrNull(it) != null } * 4 > sample.size * 3) return Charsets.UTF_8

    return languages.mapNotNull { languageCharsets(it) }
        .sortedBy { it.isLatin }
        .firstNotNullOfOrNull { it.findCharset(sample) }
        ?: WESTERN.charsets.firstNotNullOf { charsetOrNull(it) }
}

// Кодировка годится для имён файлов: латиница, цифры, «/» и «.» в ней — те же байты, что в ASCII. UTF-16, UTF-32 и EBCDIC
// — нет: имён в них ни в архивах, ни на серверах FTP не бывает
internal fun Charset.isForFileNames(): Boolean = String(ASCII_SAMPLE.toByteArray(Charsets.US_ASCII), this) == ASCII_SAMPLE

internal fun charsetOrNull(name: String): Charset? = runCatching { Charset.forName(name) }.getOrNull()

internal fun ByteString.isAscii(): Boolean {
    for (byte in this) if (byte < 0) return false
    return true
}

internal fun ByteString.toString(charset: Charset): String = String(borrowBytes(), charset)

// Строка, только если все байты верны: String() ставит вместо неверных «�»
internal class StrictDecoder(charset: Charset) {
    private val decoder = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    fun decodeOrNull(string: ByteString): String? =
        try {
            decoder.decode(ByteBuffer.wrap(string.borrowBytes())).toString()
        } catch (e: CharacterCodingException) {
            null
        }
}

// charsets: DOS, потом Windows; letters — строчные буквы языка вне ASCII. Букв нет — многобайтовая: годится, если в ней
// верны все имена
private class LanguageCharsets(val charsets: List<String>, val letters: String = "", val isLatin: Boolean = false) {
    fun findCharset(names: List<ByteString>): Charset? {
        val charsets = charsets.mapNotNull { charsetOrNull(it) }
        if (letters.isEmpty()) {
            return charsets.firstOrNull { charset ->
                val decoder = StrictDecoder(charset)
                names.all { decoder.decodeOrNull(it) != null }
            }
        }
        return charsets.maxByOrNull { charset ->
            names.sumOf { name -> name.toString(charset).count { it.lowercaseChar() in letters } }
        }
    }
}

private fun languageCharsets(locale: Locale): LanguageCharsets? {
    val isLatin = locale.script == "Latn"
    return when (locale.language) {
        "ru", "kk", "ky", "tt", "ba", "cv", "tg", "mn" -> RUSSIAN
        "uk" -> UKRAINIAN
        "be" -> BELARUSIAN
        "bg" -> BULGARIAN
        "sr", "mk" -> if (isLatin) CENTRAL_EUROPEAN else SERBIAN
        "el" -> GREEK
        "he", "iw" -> HEBREW
        "ar", "fa", "ur" -> ARABIC
        "th" -> THAI
        "ja" -> JAPANESE
        "ko" -> KOREAN
        "zh" -> if (locale.script == "Hant" || locale.country in TRADITIONAL_CHINESE_COUNTRIES) {
            TRADITIONAL_CHINESE
        } else {
            SIMPLIFIED_CHINESE
        }
        "pl", "cs", "sk", "hu", "ro", "sl", "hr", "bs", "sq" -> CENTRAL_EUROPEAN
        "tr", "az" -> TURKISH
        "lt", "lv", "et" -> BALTIC
        "vi" -> VIETNAMESE
        "en" -> ENGLISH
        "de", "fr", "es", "it", "pt", "nl", "da", "sv", "nb", "nn", "no", "fi", "is", "ca", "gl", "eu", "ga", "af", "id",
        "in", "ms" -> WESTERN
        else -> null
    }
}

private val RUSSIAN = LanguageCharsets(listOf("IBM866", "windows-1251"), "абвгдеёжзийклмнопрстуфхцчшщъыьэюя")
private val UKRAINIAN = LanguageCharsets(listOf("IBM866", "windows-1251"), "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя")
private val BELARUSIAN = LanguageCharsets(listOf("IBM866", "windows-1251"), "абвгдеёжзійклмнопрстуўфхцчшыьэюя")
private val BULGARIAN = LanguageCharsets(listOf("IBM866", "windows-1251"), "абвгдежзийклмнопрстуфхцчшщъьюя")
private val SERBIAN = LanguageCharsets(listOf("IBM855", "windows-1251"), "абвгдђѓежзѕијкќлљмнњопрстћуфхцчџш")
private val GREEK = LanguageCharsets(listOf("IBM737", "windows-1253"), "αβγδεζηθικλμνξοπρσςτυφχψωάέήίόύώϊϋΐΰ")
private val HEBREW = LanguageCharsets(listOf("IBM862", "windows-1255"), "אבגדהוזחטיךכלםמןנסעףפץצקרשת")
private val ARABIC = LanguageCharsets(listOf("ibm-720", "windows-1256"), "ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىيپچژگ")
private val THAI = LanguageCharsets(listOf("windows-874", "TIS-620"))
private val JAPANESE = LanguageCharsets(listOf("windows-31j", "Shift_JIS", "EUC-JP"))
private val KOREAN = LanguageCharsets(listOf("windows-949", "EUC-KR"))
private val SIMPLIFIED_CHINESE = LanguageCharsets(listOf("GBK", "GB18030"))
private val TRADITIONAL_CHINESE = LanguageCharsets(listOf("Big5", "GB18030"))

private const val WESTERN_LETTERS = "àáâãäåæçèéêëìíîïðñòóôõöøùúûüýþÿßœ"
private val ENGLISH = LanguageCharsets(listOf("IBM437", "windows-1252"), WESTERN_LETTERS, isLatin = true)
private val WESTERN = LanguageCharsets(listOf("IBM850", "windows-1252"), WESTERN_LETTERS, isLatin = true)
private val CENTRAL_EUROPEAN =
    LanguageCharsets(listOf("IBM852", "windows-1250"), "ąćęłńóśźżáčďéěíňřšťúůýžäĺľôŕöőüűăâîşţßđ", isLatin = true)
private val TURKISH = LanguageCharsets(listOf("IBM857", "windows-1254"), "çğıöşüâîû", isLatin = true)
private val BALTIC = LanguageCharsets(listOf("IBM775", "windows-1257"), "ąčęėįšųūžāēģīķļņäõöü", isLatin = true)
private val VIETNAMESE =
    LanguageCharsets(listOf("windows-1258"), "àáâãèéêìíòóôõùúýăđĩũơư", isLatin = true)

private val TRADITIONAL_CHINESE_COUNTRIES = setOf("TW", "HK", "MO")

private const val ASCII_SAMPLE = "AZaz09 /._-+()"

private const val AUTO_SAMPLE_SIZE = 1000
