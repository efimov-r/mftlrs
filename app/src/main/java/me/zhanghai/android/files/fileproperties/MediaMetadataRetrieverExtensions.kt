/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties

import android.media.MediaMetadataRetriever
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import me.zhanghai.android.files.util.takeIfNotBlank

fun MediaMetadataRetriever.extractMetadataNotBlank(keyCode: Int): String? =
    extractMetadata(keyCode)?.takeIfNotBlank()

private val dateFormat = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }

// @see com.android.providers.media.scan.ModernMediaScanner.parseOptionalDate
val MediaMetadataRetriever.date: Instant?
    get() {
        val date = extractMetadataNotBlank(MediaMetadataRetriever.METADATA_KEY_DATE) ?: return null
        return dateFormat.parse(date, ParsePosition(0))?.time?.let { Instant.ofEpochMilli(it) }
    }

// ISO 6709, the altitude is optional.
// @see android.media.cts.MediaRecorderTest.checkLocationInFile
val MediaMetadataRetriever.location: MediaLocation?
    get() = extractMetadataNotBlank(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { iso6709Location(it) }
