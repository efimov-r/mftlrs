/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.video

import android.util.Size
import java.time.Duration
import java.time.Instant
import me.zhanghai.android.files.fileproperties.MediaLocation
import me.zhanghai.android.files.fileproperties.MediaTrack

// @see com.android.providers.media.scan.ModernMediaScanner.scanItemVideo
// @see com.android.documentsui.inspector.MediaView.showVideoData
// @see https://github.com/GNOME/nautilus/blob/c73ad94a72f8e9a989b01858018de74182d17f0e/extensions/audio-video-properties/bacon-video-widget-properties.c#L89
class VideoInfo(
    val title: String?,
    // As displayed, with rotation applied
    val dimensions: Size?,
    val duration: Duration?,
    val date: Instant?,
    val location: MediaLocation?,
    val bitRate: Long?,
    val codecMimeType: String?,
    val frameRate: Float?,
    // Only for slow motion, when the capture frame rate is noticeably higher than the playback one
    val captureFrameRate: Float?,
    // "HDR10" or "HLG", null for SDR
    val hdr: String?,
    val audioTracks: List<MediaTrack>,
    val subtitleTracks: List<MediaTrack>
)
