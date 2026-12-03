/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.image

import android.graphics.BitmapFactory
import android.os.AsyncTask
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import java8.nio.file.Path
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.fileproperties.PathObserverLiveData
import me.zhanghai.android.files.fileproperties.focalLength35mm
import me.zhanghai.android.files.fileproperties.info.readHead
import me.zhanghai.android.files.provider.common.getLastModifiedTime
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.valueCompat
import okio.buffer
import okio.source
import java.time.Instant
import kotlin.math.roundToInt

class ImageInfoLiveData(
    path: Path,
    private val mimeType: MimeType
) : PathObserverLiveData<Stateful<ImageInfo>>(path) {
    init {
        loadValue()
        observe()
    }

    override fun loadValue() {
        value = Loading(value?.value)
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            val value = try {
                val imageInfo = when (mimeType) {
                    MimeType.IMAGE_SVG_XML -> {
                        val svg = path.newInputStream()
                            // It seems we need Okio for SVG parser to work for files with entities.
                            // Something weird is going on with buffering and mark/reset.
                            //.buffer()
                            //.use { SVG.getFromInputStream(it) }
                            .source()
                            .buffer()
                            .use { SVG.getFromInputStream(it.inputStream()) }
                        val width = svg.documentWidth
                        val height = svg.documentHeight
                        val viewBox = svg.documentViewBox
                        val dimensions = if (width != -1f && height != -1f) {
                            Size(width.roundToInt(), height.roundToInt())
                        } else if (viewBox != null) {
                            Size(viewBox.width().roundToInt(), viewBox.height().roundToInt())
                        } else {
                            null
                        }
                        val viewBoxText = viewBox?.let {
                            listOf(it.left, it.top, it.width(), it.height())
                                .joinToString(" ") { number -> number.toString().removeSuffix(".0") }
                        }
                        val svgInfo = SvgInfo(
                            svg.documentTitle?.trim()?.ifEmpty { null },
                            svg.documentDescription?.trim()?.ifEmpty { null },
                            viewBoxText
                        )
                        ImageInfo(dimensions, null, false, null, svgInfo)
                    }
                    else -> {
                        val bitmapOptions = BitmapFactory.Options()
                            .apply { inJustDecodeBounds = true }
                        path.newInputStream()
                            .buffered()
                            .use { BitmapFactory.decodeStream(it, null, bitmapOptions) }
                        val width = bitmapOptions.outWidth
                        val height = bitmapOptions.outHeight
                        // As stored, before the EXIF orientation: the sensor axes for the 35 mm equivalent.
                        val decodedDimensions = if (width != -1 && height != -1) {
                            Size(width, height)
                        } else {
                            null
                        }
                        // BitmapFactory doesn't decode Photoshop files; the header has the size.
                        val psdHeader = if (decodedDimensions == null) {
                            try {
                                parsePsdHeader(path.readHead(PSD_HEADER_SIZE))
                            } catch (e: Exception) {
                                null
                            }
                        } else {
                            null
                        }
                        val exifInfo = try {
                            val lastModifiedTime = path.getLastModifiedTime().toInstant()
                            path.newInputStream().buffered().use {
                                readExifInfo(ExifInterface(it), lastModifiedTime, decodedDimensions)
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                            null
                        }
                        // RAW photos: BitmapFactory can't decode them, EXIF has the size.
                        val storedDimensions = decodedDimensions
                            ?: psdHeader?.let { Size(it.width, it.height) }
                            ?: exifInfo?.imageSize
                        val dimensions = if (storedDimensions != null &&
                            (exifInfo?.rotationDegrees ?: 0) % 180 != 0) {
                            Size(storedDimensions.height, storedDimensions.width)
                        } else {
                            storedDimensions
                        }
                        val isAnimated = if (mimeType.value in ANIMATABLE_MIME_TYPES) {
                            try {
                                path.newInputStream().buffered().use { isAnimatedImage(it) }
                            } catch (e: Exception) {
                                e.printStackTrace()
                                false
                            }
                        } else {
                            false
                        }
                        ImageInfo(
                            dimensions, bitmapOptions.outColorSpace, isAnimated, exifInfo,
                            psdHeader = psdHeader
                        )
                    }
                }
                Success(imageInfo)
            } catch (e: Exception) {
                Failure(valueCompat.value, e)
            }
            postValue(value)
        }
    }

    private fun readExifInfo(
        exifInterface: ExifInterface,
        lastModifiedTime: Instant,
        decodedDimensions: Size?
    ): ExifInfo {
        val dateTimeOriginal = exifInterface.inferDateTimeOriginal(lastModifiedTime)
        val gpsCoordinates = exifInterface.latLong?.let { it[0] to it[1] }
        val gpsAltitude = exifInterface.gpsAltitude
        val make = exifInterface.getAttributeNotBlank(ExifInterface.TAG_MAKE)
        val model = exifInterface.getAttributeNotBlank(ExifInterface.TAG_MODEL)
        val lensModel = exifInterface.getAttributeNotBlank(ExifInterface.TAG_LENS_MODEL)
        val fNumber = exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_F_NUMBER)
        val shutterSpeedValue =
            exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_SHUTTER_SPEED_VALUE)
        val focalLength = exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_FOCAL_LENGTH)
        val exifWidth = (exifInterface.getAttributeIntOrNull(ExifInterface.TAG_PIXEL_X_DIMENSION)
            ?: exifInterface.getAttributeIntOrNull(ExifInterface.TAG_IMAGE_WIDTH))?.takeIf { it > 0 }
        val exifHeight = (exifInterface.getAttributeIntOrNull(ExifInterface.TAG_PIXEL_Y_DIMENSION)
            ?: exifInterface.getAttributeIntOrNull(ExifInterface.TAG_IMAGE_LENGTH))?.takeIf { it > 0 }
        val focalLength35mm = focalLength35mm(
            focalLength,
            exifInterface.getAttributeIntOrNull(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM),
            exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_FOCAL_PLANE_X_RESOLUTION),
            exifInterface.getAttributeDoubleOrNull(ExifInterface.TAG_FOCAL_PLANE_Y_RESOLUTION),
            exifInterface.getAttributeIntOrNull(ExifInterface.TAG_FOCAL_PLANE_RESOLUTION_UNIT),
            exifWidth ?: decodedDimensions?.width,
            exifHeight ?: decodedDimensions?.height
        )
        val photographicSensitivity =
            exifInterface.getAttributeIntOrNull(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
        val flash = exifInterface.getAttributeIntOrNull(ExifInterface.TAG_FLASH)
        val software = exifInterface.getAttributeNotBlank(ExifInterface.TAG_SOFTWARE)
        val description = exifInterface.getAttributeNotBlank(ExifInterface.TAG_IMAGE_DESCRIPTION)
            ?: exifInterface.getAttributeNotBlank(ExifInterface.TAG_USER_COMMENT)
        val artist = exifInterface.getAttributeNotBlank(ExifInterface.TAG_ARTIST)
        val copyright = exifInterface.getAttributeNotBlank(ExifInterface.TAG_COPYRIGHT)
        val imageSize = if (exifWidth != null && exifHeight != null) Size(exifWidth, exifHeight) else null
        return ExifInfo(
            dateTimeOriginal, gpsCoordinates, gpsAltitude, make, model, lensModel, fNumber,
            shutterSpeedValue, focalLength, focalLength35mm, photographicSensitivity, flash,
            software, description, artist, copyright, exifInterface.rotationDegrees, imageSize
        )
    }

    companion object {
        // Formats that may hold an animation, checked by isAnimatedImage().
        private val ANIMATABLE_MIME_TYPES = setOf(
            "image/gif", "image/png", "image/apng", "image/webp", "image/avif", "image/heif",
            "image/heic", "image/heif-sequence", "image/heic-sequence"
        )
    }
}
