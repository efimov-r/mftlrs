/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import android.content.Context
import android.icu.text.DecimalFormat
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Build
import android.text.BidiFormatter
import android.text.TextUtils
import android.text.format.Formatter
import android.util.LruCache
import android.view.View
import androidx.annotation.RequiresApi
import java.math.BigDecimal
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// Размер как Formatter.formatFileSize на Android 14+ — тот же код AOSP (roundBytes, formatRoundedBytesResult), но
// форматтеры ICU создаются один раз на язык и число знаков: система создаёт их на каждый вызов, в списке это больше
// половины построения строки. Байты (до 900) — текстом системы из кэша: там внутренние строки Android
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal object FileSizeFormat {
    private const val UNIT = 1000 // FLAG_SI_UNITS
    private const val UNIT_THRESHOLD = 900
    private val LARGER_UNITS = listOf(
        MeasureUnit.KILOBYTE,
        MeasureUnit.MEGABYTE,
        MeasureUnit.GIGABYTE,
        MeasureUnit.TERABYTE,
        MeasureUnit.PETABYTE,
    )

    private val measureFormats = ConcurrentHashMap<Pair<Locale, Int>, MeasureFormat>()
    private val byteTexts = LruCache<Pair<Locale, Long>, String>(1024)

    fun format(context: Context, sizeBytes: Long): String {
        val locale = context.resources.configuration.locales[0]
        val isNegative = sizeBytes < 0
        var result = (if (isNegative) -sizeBytes else sizeBytes).toFloat()
        var units = MeasureUnit.BYTE
        var isBytes = true
        for (nextUnits in LARGER_UNITS) {
            if (result <= UNIT_THRESHOLD) break
            units = nextUnits
            isBytes = false
            result /= UNIT
        }
        if (isBytes) {
            val key = locale to sizeBytes
            return byteTexts[key] ?: Formatter.formatFileSize(context, sizeBytes).also { byteTexts.put(key, it) }
        }

        val fractionDigits = if (result >= 100) 0 else 2 // без FLAG_SHORTER: и до 1, и до 100 — два знака
        if (isNegative) result = -result
        val measureFormat = measureFormats.getOrPut(locale to fractionDigits) { newMeasureFormat(locale, fractionDigits) }
        val text = synchronized(measureFormat) { measureFormat.format(Measure(result, units)) }
        return if (TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL) {
            BidiFormatter.getInstance(true).unicodeWrap(text)
        } else {
            text
        }
    }

    // Formatter.getNumberFormatter и formatMeasureShort
    @Suppress("DEPRECATION")
    private fun newMeasureFormat(locale: Locale, fractionDigits: Int): MeasureFormat {
        val numberFormat = NumberFormat.getInstance(locale)
        numberFormat.minimumFractionDigits = fractionDigits
        numberFormat.maximumFractionDigits = fractionDigits
        numberFormat.isGroupingUsed = false
        if (numberFormat is DecimalFormat) numberFormat.roundingMode = BigDecimal.ROUND_HALF_UP
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT, numberFormat)
    }
}
