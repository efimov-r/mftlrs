/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.audio

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.format
import me.zhanghai.android.files.file.isAudio
import me.zhanghai.android.files.file.readFileContent
import me.zhanghai.android.files.fileproperties.FilePropertiesStatefulItems
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.bitRateText
import me.zhanghai.android.files.fileproperties.channelsText
import me.zhanghai.android.files.fileproperties.codecName
import me.zhanghai.android.files.fileproperties.contentVersion
import me.zhanghai.android.files.fileproperties.filePropertyParts
import me.zhanghai.android.files.fileproperties.isLosslessAudio
import me.zhanghai.android.files.fileproperties.numberInSet
import me.zhanghai.android.files.fileproperties.sampleRateText
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.util.isMediaMetadataRetrieverCompatible

fun isAudioSectionAvailable(file: FileItem): Boolean = file.mimeType.isAudio && file.path.isMediaMetadataRetrieverCompatible

// Раздел «Аудио» (была вкладка, FilePropertiesAudioTabFragment): теги и параметры потока. Исполнитель альбома — только
// если не тот же, что у трека; трек и диск — одной строкой; кодек, каналы, битность, битрейт и частота — строкой «Формат»
@Composable
internal fun FilePropertiesAudioSection(file: FileItem) {
    val stateful = rememberMftlrsLoad("audio", file.contentVersion) {
        readFileContent(file.path, isOpenedBySystem = true) { runInterruptible { readAudioInfo(file.path) } }
    }

    FilePropertiesStatefulItems(stateful) { audioInfo ->
        audioInfo.title?.let { FilePropertyItem(stringResource(R.string.file_properties_media_title), it, copyText = it) }
        audioInfo.artist?.let { FilePropertyItem(stringResource(R.string.file_properties_audio_artist), it, copyText = it) }
        audioInfo.album?.let { FilePropertyItem(stringResource(R.string.file_properties_audio_album), it, copyText = it) }
        audioInfo.albumArtist?.takeUnless { it.equals(audioInfo.artist, true) }?.let {
            FilePropertyItem(stringResource(R.string.file_properties_audio_album_artist), it, copyText = it)
        }
        audioInfo.composer?.let {
            FilePropertyItem(stringResource(R.string.file_properties_audio_composer), it, copyText = it)
        }
        audioInfo.writer?.let { FilePropertyItem(stringResource(R.string.file_properties_audio_writer), it, copyText = it) }
        TrackItem(audioInfo.trackNumber, audioInfo.discNumber)
        audioInfo.year?.let { FilePropertyItem(stringResource(R.string.file_properties_audio_year), it) }
        audioInfo.genre?.let { FilePropertyItem(stringResource(R.string.file_properties_audio_genre), it) }
        audioInfo.duration?.let { FilePropertyItem(stringResource(R.string.file_properties_media_duration), it.format()) }
        val codecMimeType = audioInfo.codecMimeType
        filePropertyParts(
            codecMimeType?.let { codecName(it) },
            audioInfo.channelCount?.let { channelsText(it) },
            // У сжатия с потерями битность — свойство декодера, а не файла
            audioInfo.bitsPerSample?.takeIf { codecMimeType != null && isLosslessAudio(codecMimeType) }?.let {
                stringResource(R.string.file_properties_audio_bits_per_sample_format, it)
            },
            audioInfo.bitRate?.let { bitRateText(it.toLong()) },
            audioInfo.sampleRate?.let { sampleRateText(it) },
        )?.let { FilePropertyItem(stringResource(R.string.file_properties_media_format), it) }
    }
}

// «Трек: 3 из 12, диск 1 из 2»; нет трека — «Диск: 1 из 2»
@Composable
private fun TrackItem(trackTag: String?, discTag: String?) {
    val track = trackTag?.let { numberInSetText(it) }
    val disc = discTag?.let { numberInSetText(it) }

    when {
        track != null && disc != null ->
            FilePropertyItem(
                stringResource(R.string.file_properties_audio_track_number),
                stringResource(R.string.file_properties_audio_track_disc_format, track, disc),
            )
        track != null -> FilePropertyItem(stringResource(R.string.file_properties_audio_track_number), track)
        disc != null -> FilePropertyItem(stringResource(R.string.file_properties_audio_disc_number), disc)
    }
}

@Composable
private fun numberInSetText(tag: String): String {
    val numberInSet = numberInSet(tag) ?: return tag
    val total = numberInSet.total ?: return numberInSet.number.toString()
    return stringResource(R.string.file_properties_audio_number_of_format, numberInSet.number, total)
}
