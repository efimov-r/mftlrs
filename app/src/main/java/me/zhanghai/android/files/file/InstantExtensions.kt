/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 *
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.file

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Time
import android.util.LruCache
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// The text depends only on the day (the minute for today) and on the settings below, so equal ones come from a cache:
// DateUtils is slow, and a file list formats a date for every row.
private val shortFormatCache = LruCache<ShortFormatKey, String>(512)

private data class ShortFormatKey(
    val locale: Locale, // DateUtils takes the default one
    val contextLocale: Locale,
    val is24Hour: Boolean,
    val timeZone: String,
    val flags: Int,
    val time: Int, // year and day of the year, or minute of the day with FORMAT_SHOW_TIME
)

/* @see com.android.documentsui.base.Shared#formatTime(Context, long) */
@Suppress("DEPRECATION")
fun Instant.formatShort(context: Context): String {
    val time = toEpochMilli()
    val then = Time().apply { set(time) }
    val now = Time().apply { setToNow() }
    val flags = DateUtils.FORMAT_NO_NOON or DateUtils.FORMAT_NO_MIDNIGHT or
        DateUtils.FORMAT_ABBREV_ALL or when {
            then.year != now.year -> DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_DATE
            then.yearDay != now.yearDay -> DateUtils.FORMAT_SHOW_DATE
            else -> DateUtils.FORMAT_SHOW_TIME
        }
    val key = ShortFormatKey(
        locale = Locale.getDefault(),
        contextLocale = context.resources.configuration.locales[0],
        is24Hour = DateFormat.is24HourFormat(context),
        timeZone = then.timezone,
        flags = flags,
        time = if (flags and DateUtils.FORMAT_SHOW_TIME != 0) {
            then.hour * 60 + then.minute
        } else {
            then.year * 1000 + then.yearDay
        },
    )
    return shortFormatCache[key] ?: DateUtils.formatDateTime(context, time, flags).also { shortFormatCache.put(key, it) }
}

// Время с точностью до минуты: «14:32», не сегодня — «26 дек., 14:32»
fun Instant.formatShortTime(context: Context): String {
    val time = toEpochMilli()
    val dateFlags = if (DateUtils.isToday(time)) 0 else DateUtils.FORMAT_SHOW_DATE
    val flags = DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_NO_NOON or DateUtils.FORMAT_NO_MIDNIGHT or
        DateUtils.FORMAT_ABBREV_ALL or dateFlags
    return DateUtils.formatDateTime(context, time, flags)
}

fun Instant.formatLong(): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withZone(ZoneId.systemDefault())
        .format(this)
