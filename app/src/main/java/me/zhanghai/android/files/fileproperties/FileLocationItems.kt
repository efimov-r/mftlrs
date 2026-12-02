/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.awaitGetFromLocation
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.createViewLocation
import me.zhanghai.android.files.util.isGeocoderPresent
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.userFriendlyString

// Координаты снимка или видео и адрес по ним, если есть Geocoder. У обоих справа «На карте» (координаты — точка,
// адрес — поиск по нему) и копирование
@Composable
internal fun FileLocationItems(latitude: Double, longitude: Double, label: String) {
    val context = LocalContext.current
    val showOnMap = stringResource(R.string.file_properties_media_show_on_map)

    // Копируются числами через точку, как их понимают карты, — не в формате локали
    FilePropertyItem(
        stringResource(R.string.file_properties_media_coordinates),
        stringResource(R.string.file_properties_media_coordinates_format, latitude, longitude),
        copyText = "$latitude, $longitude",
        action = FilePropertyAction(R.drawable.map_icon_control_normal_24dp, showOnMap) {
            context.startActivitySafe(Intent::class.createViewLocation(latitude.toFloat(), longitude.toFloat(), label))
        },
    )
    if (!isGeocoderPresent) return
    // null — ещё ищется; пустая строка — не нашёлся
    val address by produceState<String?>(null, latitude, longitude) {
        value = try {
            Geocoder(context).awaitGetFromLocation(latitude, longitude, 1).first().userFriendlyString
        } catch (e: Exception) {
            null
        }.orEmpty()
    }
    val foundAddress = address?.ifEmpty { null }
    FilePropertyItem(
        stringResource(R.string.file_properties_media_address),
        foundAddress ?: stringResource(if (address == null) R.string.loading else R.string.unknown),
        copyText = foundAddress,
        action = foundAddress?.let {
            FilePropertyAction(R.drawable.map_icon_control_normal_24dp, showOnMap) {
                context.startActivitySafe(Uri.parse("geo:0,0?q=${Uri.encode(it)}").createViewIntent())
            }
        },
    )
}
