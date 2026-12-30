/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.image

import android.graphics.ColorSpace
import android.util.Size
import java.time.Instant

class ImageInfo(
    // As displayed, with the EXIF orientation applied
    val dimensions: Size?,
    val colorSpace: ColorSpace?,
    val isAnimated: Boolean,
    val exifInfo: ExifInfo?,
    val svgInfo: SvgInfo? = null,
    val psdHeader: PsdHeader? = null
)

// <title>, <desc> and viewBox of an SVG document
class SvgInfo(val title: String?, val description: String?, val viewBox: String?)

// @see com.android.documentsui.inspector.MediaView
// @see https://github.com/GNOME/nautilus/blob/c73ad94a72f8e9a989b01858018de74182d17f0e/extensions/image-properties/nautilus-image-properties-page.c#L198
class ExifInfo(
    val dateTimeOriginal: Instant?,
    val gpsCoordinates: Pair<Double, Double>?,
    val gpsAltitude: Double?,
    val make: String?,
    val model: String?,
    val lensModel: String?,
    val fNumber: Double?,
    val shutterSpeedValue: Double?,
    val focalLength: Double?,
    val focalLength35mm: Int?,
    val digitalZoomRatio: Double?,
    val photographicSensitivity: Int?,
    val flash: Int?,
    val software: String?,
    val description: String?,
    val artist: String?,
    val copyright: String?,
    val rotationDegrees: Int,
    // Image size from EXIF, for formats BitmapFactory can't decode (RAW)
    val imageSize: Size?
)
