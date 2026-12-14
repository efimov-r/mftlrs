/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 *
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.file

import android.content.Context
import android.os.Build
import android.text.format.Formatter
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.getQuantityString

@JvmInline
value class FileSize(val value: Long) {

    /* @see android.text.format.Formatter#formatBytes(Resources, long, int) */
    val isHumanReadableInBytes: Boolean
        get() = value <= 900

    fun formatInBytes(context: Context): String =
        context.getQuantityString(R.plurals.size_in_bytes_format, value.toInt(), value)

    // Same text as Formatter.formatFileSize; on 14+ without new ICU formatters on every call.
    fun formatHumanReadable(context: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            FileSizeFormat.format(context, value)
        } else {
            Formatter.formatFileSize(context, value)
        }

    // Fewer digits: "73 MB", "3.8 MB" instead of "72.88 MB", "3.77 MB".
    fun formatHumanReadableShort(context: Context): String =
        Formatter.formatShortFileSize(context, value)
}

fun Long.asFileSize(): FileSize = FileSize(this)
