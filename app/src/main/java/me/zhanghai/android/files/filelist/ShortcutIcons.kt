/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.contentPath
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.supportsThumbnail
import kotlin.math.roundToInt

// Иконка ярлыка из превью: картинка — адаптивная, на весь размер 108 dp (лаунчер покажет середину под своей маской);
// APK — готовая иконка приложения как есть. Превью нет или не загрузилось — null, ярлык с общей иконкой

private const val ADAPTIVE_ICON_SIZE_DP = 108

internal suspend fun loadShortcutPreviewIcon(context: Context, file: FileItem): IconCompat? {
    if (!file.supportsThumbnail) return null

    val maxSize = ShortcutManagerCompat.getIconMaxWidth(context)
    val size = (ADAPTIVE_ICON_SIZE_DP * context.resources.displayMetrics.density).roundToInt()
        .let { if (maxSize > 0) it.coerceAtMost(maxSize) else it }
    val request = ImageRequest.Builder(context)
        .data(file.contentPath to file.attributes) // та же модель, что у миниатюры в списке
        .size(size)
        .scale(Scale.FILL)
        .allowHardware(false) // из аппаратного Bitmap иконку не собрать
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null

    val bitmap = result.drawable.toBitmap()
    return if (file.mimeType.isApk) {
        IconCompat.createWithBitmap(bitmap)
    } else {
        IconCompat.createWithAdaptiveBitmap(bitmap.centerCropSquare(size))
    }
}

private fun Bitmap.centerCropSquare(size: Int): Bitmap {
    val side = minOf(width, height)
    val left = (width - side) / 2
    val top = (height - side) / 2
    val square = createBitmap(size, size)
    Canvas(square).drawBitmap(
        this,
        Rect(left, top, left + side, top + side),
        Rect(0, 0, size, size),
        Paint(Paint.FILTER_BITMAP_FLAG),
    )
    return square
}
