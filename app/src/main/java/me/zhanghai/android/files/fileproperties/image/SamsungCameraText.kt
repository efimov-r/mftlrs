/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// «Основная камера», «Телефотокамера 3×»
@Composable
internal fun samsungCameraText(camera: SamsungCamera): String =
    when (camera) {
        is SamsungCamera.UltraWide -> stringResource(R.string.file_properties_image_lens_ultra_wide)
        SamsungCamera.Main -> stringResource(R.string.file_properties_image_lens_main)
        is SamsungCamera.Telephoto ->
            stringResource(R.string.file_properties_image_lens_telephoto_format, zoomText(camera.zoom))
        SamsungCamera.Front -> stringResource(R.string.file_properties_image_lens_front)
    }

// «0,6×», «1×», «36,3×»
@Composable
internal fun zoomText(zoom: Double): String {
    val locale = LocalConfiguration.current.locales[0]
    val tenths = zoomTenths(zoom)
    return zoomTexts.getOrPut(tenths to locale) {
        val format = NumberFormat.getNumberInstance(locale)
        format.maximumFractionDigits = 1
        "${format.format(tenths / 10.0)}×"
    }
}

// NumberFormat создаётся долго, а метки нужны каждой плитке при прокрутке; разных чисел с десятыми — немного
private val zoomTexts = ConcurrentHashMap<Pair<Int, Locale>, String>()
