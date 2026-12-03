/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R
import java.text.NumberFormat
import java.util.Locale

// Части поля «Формат» и строк дорожек разделов «Аудио» и «Видео»

@Composable
internal fun bitRateText(bitsPerSecond: Long): String =
    when (val bitRate = bitRate(bitsPerSecond)) {
        is BitRate.Kilobits -> stringResource(R.string.file_properties_media_bit_rate_format, bitRate.kbps)
        is BitRate.Megabits ->
            stringResource(R.string.file_properties_media_bit_rate_mbps_format, decimalText(bitRate.mbps, 1))
    }

// 44 100 Гц → «44,1 кГц», 48 000 → «48 кГц»
@Composable
internal fun sampleRateText(hertz: Int): String =
    stringResource(R.string.file_properties_audio_sample_rate_format, decimalText(hertz / 1000.0, 3))

// 1 — моно, 2 — стерео, 6 и 8 — 5.1 и 7.1, иначе число каналов
@Composable
internal fun channelsText(channelCount: Int): String =
    when (channelCount) {
        1 -> stringResource(R.string.file_properties_media_channels_mono)
        2 -> stringResource(R.string.file_properties_media_channels_stereo)
        6 -> "5.1"
        8 -> "7.1"
        else -> pluralStringResource(R.plurals.file_properties_media_channel_count_format, channelCount, channelCount)
    }

// «30 к/с», «29,97 к/с»
@Composable
internal fun frameRateText(frameRate: Float): String =
    stringResource(R.string.file_properties_media_frame_rate_format, decimalText(frameRate.toDouble(), 2))

// Языки дорожек через запятую — названия на языке интерфейса; неизвестный код — как есть. Нет языков — null
@Composable
internal fun languagesText(codes: List<String>): String? {
    val locale = LocalConfiguration.current.locales[0]
    return codes
        .map { languageName(it, locale) }
        .distinct()
        .joinToString(stringResource(R.string.file_list_subtitle_separator))
        .ifEmpty { null }
}

// Число в формате языка интерфейса, без нулей в конце дробной части
@Composable
private fun decimalText(value: Double, maxFractionDigits: Int): String {
    val format = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
    format.maximumFractionDigits = maxFractionDigits
    return format.format(value)
}

// Код ISO 639: двухбуквенный или трёхбуквенный (у MP4 и MKV), в том числе библиографический («ger», «fre»); тег BCP 47
// («en-US») — по языку
internal fun languageName(code: String, locale: Locale): String {
    val normalized = code.lowercase()
    val twoLetter = if (normalized.length == 3) {
        THREE_LETTER_LANGUAGES[BIBLIOGRAPHIC_LANGUAGES[normalized] ?: normalized] ?: return code
    } else {
        normalized
    }
    val name = Locale.forLanguageTag(twoLetter).getDisplayLanguage(locale)
    return if (name.isEmpty() || name == twoLetter) code else name
}

// ISO 639-2/T → 639-1 по языкам, которые знает система
private val THREE_LETTER_LANGUAGES: Map<String, String> by lazy {
    Locale.getISOLanguages().associateBy { runCatching { Locale.forLanguageTag(it).isO3Language }.getOrDefault("") }
}

// ISO 639-2/B → 639-2/T: у этих языков два трёхбуквенных кода, система знает только второй
private val BIBLIOGRAPHIC_LANGUAGES = mapOf(
    "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho", "cze" to "ces", "dut" to "nld",
    "fre" to "fra", "geo" to "kat", "ger" to "deu", "gre" to "ell", "ice" to "isl", "mac" to "mkd", "mao" to "mri",
    "may" to "msa", "per" to "fas", "rum" to "ron", "slo" to "slk", "tib" to "bod", "wel" to "cym",
)
