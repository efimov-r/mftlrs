/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

// Камеру и зум показываем, только если mftlrs стоит на телефоне из таблицы; фото при этом — с любого из них
internal val isSamsungCameraPhone: Boolean by lazy { samsungPhone(Build.MANUFACTURER, Build.MODEL) != null }

// Блокирует: читает начало файла до EXIF, поток не закрывает
internal fun readSamsungShot(input: InputStream): SamsungShot? =
    try {
        val exifInterface = ExifInterface(ExifInputStream(input))
        samsungShot(
            exifInterface.getAttributeNotBlank(ExifInterface.TAG_MAKE),
            exifInterface.getAttributeNotBlank(ExifInterface.TAG_MODEL),
            exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_FOCAL_LENGTH),
            exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_F_NUMBER),
            exifInterface.getAttributeIntOrNull(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM),
            exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_DIGITAL_ZOOM_RATIO),
        )
    } catch (e: IOException) {
        null // не прочитался сам файл — об этом скажет декодирование миниатюры
    }

// В HEIC ExifInterface считает концом файла то, что available() отвечает сейчас, а поток Okio — только прочитанное
private class ExifInputStream(input: InputStream) : FilterInputStream(input) {
    override fun available(): Int = 1 shl 30
}
