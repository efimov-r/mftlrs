/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import android.media.MediaExtractor
import android.media.MediaFormat
import java8.nio.file.Path
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.util.setDataSource

private val log = Logger("Properties")

// Дорожка звука, видео или субтитров: MIME, каналы, частота кадров, язык (код ISO 639, «und» — нет)
class MediaTrack(
    val mimeType: String,
    val channelCount: Int?,
    val frameRate: Float?,
    val language: String?,
) {
    val isAudio: Boolean
        get() = mimeType.startsWith("audio/")

    val isVideo: Boolean
        get() = mimeType.startsWith("video/")

    val isSubtitle: Boolean
        get() = mimeType.startsWith("text/") || mimeType == "application/x-subrip"
}

// Дорожки файла через MediaExtractor — в фоне. Не прочитались — пусто: остальные поля раздела от них не зависят
fun readMediaTracks(path: Path): List<MediaTrack> {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(path)
        (0 until extractor.trackCount).map { index ->
            val format = extractor.getTrackFormat(index)
            MediaTrack(
                mimeType = format.getString(MediaFormat.KEY_MIME).orEmpty(),
                channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0).takeIf { it > 0 },
                frameRate = format.getNumber(MediaFormat.KEY_FRAME_RATE)?.toFloat()?.takeIf { it > 0 },
                language = format.getString(MediaFormat.KEY_LANGUAGE)?.takeIf { it.isNotBlank() && it != "und" },
            )
        }
    } catch (e: Exception) {
        log.d(e) { "Не прочитаны дорожки ${path.toLogString()}" }
        emptyList()
    } finally {
        extractor.release()
    }
}
