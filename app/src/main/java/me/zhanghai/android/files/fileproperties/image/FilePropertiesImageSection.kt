/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import android.graphics.ColorSpace
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.formatLong
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.readFileContent
import me.zhanghai.android.files.fileproperties.Equipment
import me.zhanghai.android.files.fileproperties.FileLocationItem
import me.zhanghai.android.files.fileproperties.FilePropertiesStatefulItems
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.ShutterSpeed
import me.zhanghai.android.files.fileproperties.contentVersion
import me.zhanghai.android.files.fileproperties.equipment
import me.zhanghai.android.files.fileproperties.filePropertyParts
import me.zhanghai.android.files.fileproperties.flashFired
import me.zhanghai.android.files.fileproperties.megapixels
import me.zhanghai.android.files.fileproperties.shutterSpeed
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import java.text.NumberFormat

fun isImageSectionAvailable(file: FileItem): Boolean = file.mimeType.isImage

// Раздел «Изображение» (была вкладка, FilePropertiesImageTabFragment): размеры с учётом поворота и мегапиксели (у RAW —
// из EXIF, у PSD — из заголовка), «Формат» — цветовое пространство и анимация, у PSD — цветовая модель, бит на канал и
// каналы; у SVG — название, описание и viewBox; затем EXIF
@Composable
internal fun FilePropertiesImageSection(file: FileItem) {
    val stateful = rememberMftlrsLoad("image", file.contentVersion) {
        readFileContent(file.path) { runInterruptible { readImageInfo(file.path, file.mimeType) } }
    }

    FilePropertiesStatefulItems(stateful) { imageInfo ->
        FilePropertyItem(
            stringResource(R.string.file_properties_media_dimensions),
            imageInfo.dimensions?.let { dimensionsText(it, isVector = file.mimeType == MimeType.IMAGE_SVG_XML) }
                ?: stringResource(R.string.unknown),
        )
        val psdHeader = imageInfo.psdHeader
        filePropertyParts(
            imageInfo.colorSpace?.let { colorSpaceName(it) },
            if (imageInfo.isAnimated) stringResource(R.string.file_properties_image_animated) else null,
            psdHeader?.let {
                when (it.colorMode) {
                    0 -> stringResource(R.string.file_properties_image_psd_bitmap)
                    1 -> stringResource(R.string.file_properties_image_psd_grayscale)
                    2 -> stringResource(R.string.file_properties_image_psd_indexed)
                    3 -> "RGB"
                    4 -> "CMYK"
                    7 -> stringResource(R.string.file_properties_image_psd_multichannel)
                    8 -> stringResource(R.string.file_properties_image_psd_duotone)
                    9 -> "Lab"
                    else -> null
                }
            },
            psdHeader?.let { stringResource(R.string.file_properties_audio_bits_per_sample_format, it.depth) },
            psdHeader?.let {
                pluralStringResource(R.plurals.file_properties_media_channel_count_format, it.channels, it.channels)
            },
        )?.let { FilePropertyItem(stringResource(R.string.file_properties_media_format), it) }
        imageInfo.svgInfo?.let { svgInfo ->
            svgInfo.title?.let { FilePropertyItem(stringResource(R.string.file_properties_media_title), it, copyText = it) }
            svgInfo.description?.let {
                FilePropertyItem(stringResource(R.string.file_properties_image_description), it, copyText = it)
            }
            svgInfo.viewBox?.let { FilePropertyItem("viewBox", it, copyText = it, isMonospace = true) }
        }
        val exifInfo = imageInfo.exifInfo ?: return@FilePropertiesStatefulItems
        exifInfo.dateTimeOriginal?.let {
            FilePropertyItem(stringResource(R.string.file_properties_media_date_time), it.formatLong())
        }
        exifInfo.gpsCoordinates?.let { (latitude, longitude) ->
            FileLocationItem(latitude, longitude, exifInfo.gpsAltitude, file.path.name)
        }
        equipment(exifInfo.make, exifInfo.model)?.let {
            FilePropertyItem(
                stringResource(R.string.file_properties_image_equipment),
                when (it) {
                    is Equipment.One -> it.name
                    is Equipment.MakeAndModel ->
                        stringResource(R.string.file_properties_image_equipment_format, it.make, it.model)
                },
            )
        }
        val samsungShot = if (isSamsungCameraPhone) {
            samsungShot(
                exifInfo.make, exifInfo.model, exifInfo.focalLength, exifInfo.fNumber, exifInfo.focalLength35mm,
                exifInfo.digitalZoomRatio,
            )
        } else {
            null
        }
        (exifInfo.lensModel ?: samsungShot?.let { samsungCameraText(it.camera) })?.let {
            FilePropertyItem(stringResource(R.string.file_properties_image_lens), it)
        }
        samsungShot?.zoom?.let {
            FilePropertyItem(stringResource(R.string.file_properties_image_zoom), zoomText(it))
        }
        exifInfo.fNumber?.let {
            FilePropertyItem(
                stringResource(R.string.file_properties_image_f_number),
                stringResource(R.string.file_properties_image_f_number_format, it),
            )
        }
        exifInfo.shutterSpeedValue?.let {
            FilePropertyItem(
                stringResource(R.string.file_properties_image_shutter_speed),
                when (val speed = shutterSpeed(it)) {
                    is ShutterSpeed.Seconds -> speed.seconds.toString()
                    is ShutterSpeed.Fraction ->
                        stringResource(R.string.file_properties_image_shutter_speed_with_denominator_format, speed.denominator)
                },
            )
        }
        exifInfo.focalLength?.let { focalLength ->
            FilePropertyItem(
                stringResource(R.string.file_properties_image_focal_length),
                exifInfo.focalLength35mm?.let {
                    stringResource(R.string.file_properties_image_focal_length_35mm_format, focalLength, it)
                } ?: stringResource(R.string.file_properties_image_focal_length_format, focalLength),
            )
        }
        exifInfo.photographicSensitivity?.let {
            FilePropertyItem(
                stringResource(R.string.file_properties_image_photographic_sensitivity),
                stringResource(R.string.file_properties_image_photographic_sensitivity_format, it),
            )
        }
        exifInfo.flash?.let { flashFired(it) }?.let { isFired ->
            FilePropertyItem(
                stringResource(R.string.file_properties_image_flash),
                stringResource(
                    if (isFired) R.string.file_properties_image_flash_fired else R.string.file_properties_image_flash_not_fired
                ),
            )
        }
        exifInfo.software?.let { FilePropertyItem(stringResource(R.string.file_properties_image_software), it) }
        exifInfo.description?.let {
            FilePropertyItem(stringResource(R.string.file_properties_image_description), it, copyText = it)
        }
        exifInfo.artist?.let { FilePropertyItem(stringResource(R.string.file_properties_image_artist), it, copyText = it) }
        exifInfo.copyright?.let {
            FilePropertyItem(stringResource(R.string.file_properties_image_copyright), it, copyText = it)
        }
    }
}

// «3000 × 4000 (12 Мп)»; у векторной картинки и совсем маленькой — без мегапикселей
@Composable
private fun dimensionsText(dimensions: Size, isVector: Boolean): String {
    val megapixels = if (isVector) null else megapixels(dimensions.width, dimensions.height)
    megapixels ?: return stringResource(R.string.file_properties_media_dimensions_format, dimensions.width, dimensions.height)
    val format = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
    format.maximumFractionDigits = 1
    return stringResource(
        R.string.file_properties_image_dimensions_megapixels_format,
        dimensions.width,
        dimensions.height,
        format.format(megapixels),
    )
}

// Частые пространства — коротким названием, остальные — как называет система
private fun colorSpaceName(colorSpace: ColorSpace): String =
    COLOR_SPACE_NAMES.entries.firstOrNull { ColorSpace.get(it.key) == colorSpace }?.value ?: colorSpace.name

private val COLOR_SPACE_NAMES = mapOf(
    ColorSpace.Named.SRGB to "sRGB",
    ColorSpace.Named.LINEAR_SRGB to "Linear sRGB",
    ColorSpace.Named.EXTENDED_SRGB to "Extended sRGB",
    ColorSpace.Named.DISPLAY_P3 to "Display P3",
    ColorSpace.Named.DCI_P3 to "DCI-P3",
    ColorSpace.Named.ADOBE_RGB to "Adobe RGB",
    ColorSpace.Named.PRO_PHOTO_RGB to "ProPhoto RGB",
    ColorSpace.Named.BT709 to "BT.709",
    ColorSpace.Named.BT2020 to "BT.2020",
)
