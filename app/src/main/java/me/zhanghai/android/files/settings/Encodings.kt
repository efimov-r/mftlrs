/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.icu.util.ULocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.archive.archiver.isForFileNames
import java.nio.charset.Charset
import java.util.Locale

// Все кодировки Java: имя (для настройки и FTP-сервера) и название для показа. Имена файлов в архивах, кодировка
// FTP-сервера, текстовый редактор. Charset.availableCharsets() создаёт все ~170 кодировок (на Android — конвертеры ICU),
// поэтому список собирается один раз на процесс и в фоне, а не в кадре
internal object Encodings {
    @Volatile
    var list: List<Pair<String, String>>? = null
        private set

    // Без UTF-16, UTF-32 и EBCDIC: имён файлов в них не бывает (isForFileNames)
    @Volatile
    var fileNameList: List<Pair<String, String>>? = null
        private set

    // Частые кодировки имён, с пояснением
    val frequentFileNameEncodings: List<String>
        get() = FREQUENT_ENCODINGS.map { it.name }

    suspend fun load(): List<Pair<String, String>> =
        list ?: withContext(Dispatchers.Default) {
            Charset.availableCharsets().map { (name, charset) -> name to charset.displayName() }
        }.also { list = it }

    suspend fun loadForFileNames(): List<Pair<String, String>> =
        fileNameList ?: load().let { all ->
            withContext(Dispatchers.Default) { all.filter { (name, _) -> Charset.forName(name).isForFileNames() } }
        }.also { fileNameList = it }

    // Название одной кодировки — без сборки всего списка
    fun displayName(name: String): String = runCatching { Charset.forName(name).displayName() }.getOrDefault(name)

    // «Кириллица, DOS (CP866)»; у нечастых — просто название
    fun label(name: String, context: Context): String =
        FREQUENT_ENCODINGS.find { it.name == name }?.getLabel(context) ?: displayName(name)
}

// code — короткое имя, под которым кодировку знают; letters — чьи буквы, null — любые; system — где она обычна
private class FrequentEncoding(
    val name: String,
    private val code: String,
    private val letters: Letters? = null,
    private val system: String? = null,
) {
    fun getLabel(context: Context): String {
        val locale = context.resources.configuration.locales[0]
        val letters = letters?.getName(context, locale)?.replaceFirstChar { it.titlecase(locale) } ?: return code
        return listOfNotNull(letters, system).joinToString(", ") + " ($code)"
    }
}

private enum class Letters(val getName: (Context, Locale) -> String) {
    CYRILLIC({ _, locale -> Locale.Builder().setScript("Cyrl").build().getDisplayScript(locale) }),
    WESTERN_EUROPEAN({ context, _ -> context.getString(R.string.encoding_western_european) }),
    CENTRAL_EUROPEAN({ context, _ -> context.getString(R.string.encoding_central_european) }),
    SIMPLIFIED_CHINESE({ _, locale -> languageName("zh-Hans", locale) }),
    TRADITIONAL_CHINESE({ _, locale -> languageName("zh-Hant", locale) }),
    JAPANESE({ _, locale -> languageName("ja", locale) }),
    KOREAN({ _, locale -> languageName("ko", locale) }),
}

private fun languageName(tag: String, locale: Locale): String =
    ULocale.forLanguageTag(tag).getDisplayNameWithDialect(ULocale.forLocale(locale))

private val FREQUENT_ENCODINGS = listOf(
    FrequentEncoding("UTF-8", "UTF-8"),
    FrequentEncoding("IBM866", "CP866", Letters.CYRILLIC, "DOS"),
    FrequentEncoding("windows-1251", "CP1251", Letters.CYRILLIC, "Windows"),
    FrequentEncoding("KOI8-R", "KOI8-R", Letters.CYRILLIC),
    FrequentEncoding("IBM850", "CP850", Letters.WESTERN_EUROPEAN, "DOS"),
    FrequentEncoding("windows-1252", "CP1252", Letters.WESTERN_EUROPEAN, "Windows"),
    FrequentEncoding("IBM852", "CP852", Letters.CENTRAL_EUROPEAN, "DOS"),
    FrequentEncoding("windows-1250", "CP1250", Letters.CENTRAL_EUROPEAN, "Windows"),
    FrequentEncoding("GBK", "GBK", Letters.SIMPLIFIED_CHINESE),
    FrequentEncoding("Big5", "Big5", Letters.TRADITIONAL_CHINESE),
    FrequentEncoding("Shift_JIS", "Shift_JIS", Letters.JAPANESE),
    FrequentEncoding("EUC-KR", "EUC-KR", Letters.KOREAN),
)
