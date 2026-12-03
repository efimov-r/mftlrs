/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.video

import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.AsyncTask
import android.util.Size
import java.time.Duration
import java8.nio.file.Path
import me.zhanghai.android.files.fileproperties.PathObserverLiveData
import me.zhanghai.android.files.fileproperties.date
import me.zhanghai.android.files.fileproperties.extractMetadataNotBlank
import me.zhanghai.android.files.fileproperties.location
import me.zhanghai.android.files.fileproperties.readMediaTracks
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.setDataSource
import me.zhanghai.android.files.util.valueCompat

class VideoInfoLiveData(path: Path) : PathObserverLiveData<Stateful<VideoInfo>>(path) {
    init {
        loadValue()
        observe()
    }

    override fun loadValue() {
        value = Loading(value?.value)
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            val value = try {
                val tracks = readMediaTracks(path)
                val videoTrack = tracks.firstOrNull { it.isVideo }
                val videoInfo = MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(path)
                    val title = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_TITLE
                    )
                    val width = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
                    )?.toIntOrNull()
                    val height = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
                    )?.toIntOrNull()
                    // Phones store portrait videos as landscape frames with a rotation.
                    val rotation = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                    )?.toIntOrNull() ?: 0
                    val dimensions = if (width != null && height != null) {
                        if (rotation % 180 != 0) Size(height, width) else Size(width, height)
                    } else {
                        null
                    }
                    val duration = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_DURATION
                    )?.toLongOrNull()?.let { Duration.ofMillis(it) }
                    val date = retriever.date
                    val location = retriever.location
                    val bitRate = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_BITRATE
                    )?.toLongOrNull()
                    // The container may not declare the frame rate; fall back to frames per second.
                    val frameCount = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT
                    )?.toLongOrNull()
                    val frameRate = videoTrack?.frameRate
                        ?: if (frameCount != null && duration != null && !duration.isZero) {
                            frameCount * 1000f / duration.toMillis()
                        } else {
                            null
                        }
                    val captureFrameRate = retriever.extractMetadataNotBlank(
                        MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE
                    )?.toFloatOrNull()?.takeIf { frameRate != null && it > frameRate * 1.5f }
                    val hdr = when (
                        retriever.extractMetadataNotBlank(
                            MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER
                        )?.toIntOrNull()
                    ) {
                        MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10"
                        MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                        else -> null
                    }
                    VideoInfo(
                        title, dimensions, duration, date, location, bitRate, videoTrack?.mimeType,
                        frameRate, captureFrameRate, hdr, tracks.filter { it.isAudio },
                        tracks.filter { it.isSubtitle }
                    )
                }
                Success(videoInfo)
            } catch (e: Exception) {
                Failure(valueCompat.value, e)
            }
            postValue(value)
        }
    }
}
