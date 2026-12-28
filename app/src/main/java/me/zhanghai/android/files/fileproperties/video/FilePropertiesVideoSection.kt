/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.video

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.format
import me.zhanghai.android.files.file.formatLong
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.readFileContent
import me.zhanghai.android.files.fileproperties.FileLocationItem
import me.zhanghai.android.files.fileproperties.FilePropertiesStatefulItems
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.MediaTrack
import me.zhanghai.android.files.fileproperties.bitRateText
import me.zhanghai.android.files.fileproperties.channelsText
import me.zhanghai.android.files.fileproperties.codecName
import me.zhanghai.android.files.fileproperties.contentVersion
import me.zhanghai.android.files.fileproperties.filePropertyParts
import me.zhanghai.android.files.fileproperties.frameRateText
import me.zhanghai.android.files.fileproperties.languagesText
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.util.isMediaMetadataRetrieverCompatible

fun isVideoSectionAvailable(file: FileItem): Boolean = file.mimeType.isVideo && file.path.isMediaMetadataRetrieverCompatible

// Раздел «Видео» (была вкладка, FilePropertiesVideoTabFragment). «Формат» — кодек, размеры с учётом поворота, частота
// кадров (у замедленной — и частота съёмки), HDR, битрейт; ниже — звуковые дорожки и субтитры, если есть
@Composable
internal fun FilePropertiesVideoSection(file: FileItem) {
    val stateful = rememberMftlrsLoad("video", file.contentVersion) {
        readFileContent(file.path, isOpenedBySystem = true) { runInterruptible { readVideoInfo(file.path) } }
    }

    FilePropertiesStatefulItems(stateful) { videoInfo ->
        videoInfo.title?.let { FilePropertyItem(stringResource(R.string.file_properties_media_title), it, copyText = it) }
        val codecMimeType = videoInfo.codecMimeType
        filePropertyParts(
            codecMimeType?.let { codecName(it) },
            videoInfo.dimensions?.let {
                stringResource(R.string.file_properties_media_dimensions_format, it.width, it.height)
            },
            videoInfo.frameRate?.let { frameRate ->
                val text = frameRateText(frameRate)
                videoInfo.captureFrameRate?.let {
                    stringResource(R.string.file_properties_video_capture_frame_rate_format, text, frameRateText(it))
                } ?: text
            },
            // У Dolby Vision HDR — сам кодек
            videoInfo.hdr?.takeIf { codecMimeType != DOLBY_VISION_MIME_TYPE },
            videoInfo.bitRate?.let { bitRateText(it) },
        )?.let { FilePropertyItem(stringResource(R.string.file_properties_media_format), it) }
        videoInfo.duration?.let { FilePropertyItem(stringResource(R.string.file_properties_media_duration), it.format()) }
        videoInfo.date?.let { FilePropertyItem(stringResource(R.string.file_properties_media_date_time), it.formatLong()) }
        videoInfo.location?.let { FileLocationItem(it.latitude, it.longitude, it.altitude, file.path.name) }
        AudioTracksItem(videoInfo.audioTracks)
        SubtitleTracksItem(videoInfo.subtitleTracks)
    }
}

// «Аудио: AAC · стерео · 2 дорожки · русский, английский» — кодек и каналы первой дорожки
@Composable
private fun AudioTracksItem(tracks: List<MediaTrack>) {
    val firstTrack = tracks.firstOrNull() ?: return
    val text = filePropertyParts(
        codecName(firstTrack.mimeType),
        firstTrack.channelCount?.let { channelsText(it) },
        tracks.size.takeIf { it > 1 }?.let {
            pluralStringResource(R.plurals.file_properties_media_track_count_format, it, it)
        },
        languagesText(tracks.mapNotNull { it.language }),
    ) ?: return
    FilePropertyItem(stringResource(R.string.file_properties_audio), text)
}

// «Субтитры: 2 дорожки · русский, английский»
@Composable
private fun SubtitleTracksItem(tracks: List<MediaTrack>) {
    if (tracks.isEmpty()) return
    val text = filePropertyParts(
        pluralStringResource(R.plurals.file_properties_media_track_count_format, tracks.size, tracks.size),
        languagesText(tracks.mapNotNull { it.language }),
    ) ?: return
    FilePropertyItem(stringResource(R.string.file_properties_video_subtitles), text)
}

private const val DOLBY_VISION_MIME_TYPE = "video/dolby-vision"
