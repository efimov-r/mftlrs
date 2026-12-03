/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import android.content.Intent
import android.location.Geocoder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.awaitGetFromLocation
import me.zhanghai.android.files.util.createViewLocation
import me.zhanghai.android.files.util.isGeocoderPresent
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.userFriendlyString

// Место снимка или видео одной строкой: значение — адрес по координатам (Geocoder), под ним координаты и высота; пока
// адрес ищется или его нет — значением координаты. Справа «На карте» по координатам и копирование координат
@Composable
internal fun FileLocationItem(latitude: Double, longitude: Double, altitude: Double?, label: String) {
    val context = LocalContext.current
    val address by produceState<String?>(null, latitude, longitude) { // null — ищется, не нашёлся или Geocoder нет
        if (!isGeocoderPresent) return@produceState
        value = try {
            Geocoder(context).awaitGetFromLocation(latitude, longitude, 1).first().userFriendlyString?.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }
    val coordinates = stringResource(R.string.file_properties_media_coordinates_format, latitude, longitude)
    val altitudeText = altitude?.let { stringResource(R.string.file_properties_image_gps_altitude_format, it) }

    FilePropertyItem(
        label = stringResource(R.string.file_properties_media_address),
        text = address ?: coordinates,
        copyText = "$latitude, $longitude", // числами через точку, как их понимают карты, — не в формате локали
        supportingText = filePropertyParts(coordinates.takeIf { address != null }, altitudeText),
        action = FilePropertyAction(
            R.drawable.map_icon_control_normal_24dp,
            stringResource(R.string.file_properties_media_show_on_map),
        ) {
            context.startActivitySafe(Intent::class.createViewLocation(latitude.toFloat(), longitude.toFloat(), label))
        },
    )
}
