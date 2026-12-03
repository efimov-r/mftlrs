/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import me.zhanghai.android.files.fileproperties.checksum.ChecksumAlgorithm
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

// Расчёты «Свойств» без Android и ресурсов — проверяются unit-тестами; текст собирает Compose

internal sealed interface ChecksumCompareResult {
    data object Empty : ChecksumCompareResult

    data class Match(val algorithm: ChecksumAlgorithm) : ChecksumCompareResult

    data class PrefixMatch(val algorithm: ChecksumAlgorithm) : ChecksumCompareResult

    data object NoMatch : ChecksumCompareResult
}

// Сравнение введённой суммы с посчитанными: без учёта регистра и пробелов по краям; полное совпадение
// важнее совпадения начала
internal fun compareChecksum(checksums: Map<ChecksumAlgorithm, String>, input: String): ChecksumCompareResult {
    val text = input.trim()
    if (text.isEmpty()) return ChecksumCompareResult.Empty
    checksums.entries.firstOrNull { it.value.equals(text, true) }
        ?.let { return ChecksumCompareResult.Match(it.key) }
    checksums.entries.firstOrNull { it.value.startsWith(text, true) }
        ?.let { return ChecksumCompareResult.PrefixMatch(it.key) }
    return ChecksumCompareResult.NoMatch
}

// Камера из EXIF: модель, если она уже начинается с производителя, иначе производитель и модель
internal sealed interface Equipment {
    data class One(val name: String) : Equipment

    data class MakeAndModel(val make: String, val model: String) : Equipment
}

internal fun equipment(make: String?, model: String?): Equipment? =
    when {
        make != null && model != null ->
            if (model.startsWith(make, true)) Equipment.One(model) else Equipment.MakeAndModel(make, model)
        make != null -> Equipment.One(make)
        model != null -> Equipment.One(model)
        else -> null
    }

// Выдержка из EXIF ShutterSpeedValue (APEX): от секунды и длиннее — секунды с одним знаком,
// короче — 1/N. @see com.android.documentsui.inspector.MediaView.formatShutterSpeed
internal sealed interface ShutterSpeed {
    data class Seconds(val seconds: Double) : ShutterSpeed

    data class Fraction(val denominator: Int) : ShutterSpeed
}

internal fun shutterSpeed(value: Double): ShutterSpeed =
    if (value <= 0) {
        ShutterSpeed.Seconds((2.0.pow(-value) * 10.0).roundToInt() / 10.0)
    } else {
        ShutterSpeed.Fraction(2.0.pow(value).toInt() + 1)
    }

// Битрейт: меньше 1 Мбит/с — целые кбит/с, дальше — Мбит/с с одним знаком
internal sealed interface BitRate {
    data class Kilobits(val kbps: Long) : BitRate

    data class Megabits(val mbps: Double) : BitRate
}

internal fun bitRate(bitsPerSecond: Long): BitRate =
    if (bitsPerSecond < 1_000_000) {
        BitRate.Kilobits(bitsPerSecond / 1000)
    } else {
        BitRate.Megabits((bitsPerSecond / 100_000.0).roundToInt() / 10.0)
    }

// Номер трека или диска из тега: «3», «03», «3/12»; общее число 0 — как нет. Не разобрать — null: тег показывается
// как есть
internal data class NumberInSet(val number: Int, val total: Int?)

internal fun numberInSet(tag: String): NumberInSet? {
    val parts = tag.split('/').map { it.trim() }
    if (parts.size > 2) return null
    val number = parts[0].toIntOrNull() ?: return null
    if (parts.size == 1) return NumberInSet(number, null)
    val total = parts[1].toIntOrNull() ?: return null
    return NumberInSet(number, total.takeIf { it > 0 })
}

// Мегапиксели с одним знаком; меньше 0,1 — null: у значков и миниатюр число ничего не говорит
internal fun megapixels(width: Int, height: Int): Double? {
    val value = (width.toLong() * height / 100_000.0).roundToInt() / 10.0
    return value.takeIf { it >= 0.1 }
}

// Фокусное в 35-мм эквиваленте: тег FocalLengthIn35mmFilm (0 — неизвестно), иначе по размеру матрицы — из разрешения
// фокальной плоскости (пикселей на единицу; единица 2 — дюйм, по умолчанию, 3 — см) и размеров снимка в пикселях без
// учёта поворота. Кроп-фактор — 43,27 мм (диагональ кадра 36 × 24) / диагональ матрицы. Данных нет — null
internal fun focalLength35mm(
    focalLength: Double?,
    focalLength35mmTag: Int?,
    focalPlaneXResolution: Double?,
    focalPlaneYResolution: Double?,
    focalPlaneResolutionUnit: Int?,
    width: Int?,
    height: Int?,
): Int? {
    if (focalLength35mmTag != null && focalLength35mmTag > 0) return focalLength35mmTag
    if (focalLength == null || focalLength <= 0) return null
    val unitMillimeters = when (focalPlaneResolutionUnit ?: 2) {
        2 -> 25.4
        3 -> 10.0
        else -> return null
    }
    if (focalPlaneXResolution == null || focalPlaneXResolution <= 0) return null
    if (focalPlaneYResolution == null || focalPlaneYResolution <= 0) return null
    if (width == null || width <= 0 || height == null || height <= 0) return null

    val sensorWidth = width / focalPlaneXResolution * unitMillimeters
    val sensorHeight = height / focalPlaneYResolution * unitMillimeters
    return (focalLength * FULL_FRAME_DIAGONAL_MILLIMETERS / hypot(sensorWidth, sensorHeight)).roundToInt()
}

private const val FULL_FRAME_DIAGONAL_MILLIMETERS = 43.27

// Вспышка из EXIF Flash: бит 0 — сработала, бит 5 — вспышки у камеры нет (тогда null — строку не показывать)
internal fun flashFired(flash: Int): Boolean? = if (flash and 0x20 != 0) null else flash and 0x01 != 0

// Место видео или аудио по ISO 6709 (METADATA_KEY_LOCATION, метка «©xyz» в MP4): «+48.8584+002.2945/», с высотой в
// метрах — «+48.8584+002.2945+035.000/», после высоты может стоять система координат «CRSWGS_84», косой черты в конце
// может не быть. Только градусы с долями: запись с минутами и секундами («+4851.50+00217.67/») даёт числа вне
// диапазона — null
data class MediaLocation(val latitude: Double, val longitude: Double, val altitude: Double?)

internal fun iso6709Location(value: String): MediaLocation? {
    val match = ISO_6709_LOCATION.matchEntire(value.trim()) ?: return null
    val (latitudeText, longitudeText, altitudeText) = match.destructured
    val latitude = latitudeText.toDouble()
    val longitude = longitudeText.toDouble()
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return MediaLocation(latitude, longitude, altitudeText.takeIf { it.isNotEmpty() }?.toDouble())
}

private val ISO_6709_LOCATION = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)?(?:CRS[^/]*)?/?""")

// Кодек по MIME дорожки MediaExtractor; неизвестный — подтип MIME без «x-» заглавными
internal fun codecName(mimeType: String): String =
    CODEC_NAMES[mimeType.lowercase()] ?: mimeType.substringAfter('/').removePrefix("x-").uppercase()

// Сжатие без потерь: у них битность — свойство файла, у остальных — только декодера
internal fun isLosslessAudio(mimeType: String): Boolean = mimeType.lowercase() in LOSSLESS_AUDIO_MIME_TYPES

private val CODEC_NAMES = mapOf(
    "audio/mpeg" to "MP3",
    "audio/mpeg-l1" to "MP1",
    "audio/mpeg-l2" to "MP2",
    "audio/mp4a-latm" to "AAC",
    "audio/flac" to "FLAC",
    "audio/opus" to "Opus",
    "audio/vorbis" to "Vorbis",
    "audio/raw" to "PCM",
    "audio/alac" to "ALAC",
    "audio/ac3" to "AC-3",
    "audio/eac3" to "E-AC-3",
    "audio/eac3-joc" to "E-AC-3 JOC",
    "audio/ac4" to "AC-4",
    "audio/true-hd" to "TrueHD",
    "audio/vnd.dts" to "DTS",
    "audio/vnd.dts.hd" to "DTS-HD",
    "audio/3gpp" to "AMR-NB",
    "audio/amr-wb" to "AMR-WB",
    "audio/g711-alaw" to "G.711 A-law",
    "audio/g711-mlaw" to "G.711 μ-law",
    "video/avc" to "H.264",
    "video/hevc" to "HEVC",
    "video/av01" to "AV1",
    "video/x-vnd.on2.vp8" to "VP8",
    "video/x-vnd.on2.vp9" to "VP9",
    "video/mp4v-es" to "MPEG-4",
    "video/3gpp" to "H.263",
    "video/mpeg2" to "MPEG-2",
    "video/dolby-vision" to "Dolby Vision",
)

private val LOSSLESS_AUDIO_MIME_TYPES = setOf("audio/flac", "audio/alac", "audio/raw", "audio/true-hd")
