/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.provider.common.newInputStream
import java.time.Duration

// Раздел «Субтитры»: SRT и VTT — строки со «-->», ASS и SSA — строки «Dialogue:»; длительность — самый поздний конец
internal object SubtitleInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val isAss = file.extension.lowercase().substringAfterLast('.') in setOf("ass", "ssa")
        val stats = file.path.newInputStream().bufferedReader().useLines { subtitleStats(it, isAss) }
        return buildList {
            addNumber(R.string.file_properties_info_cues, stats.cues.toLong())
            stats.end?.let { this += field(R.string.file_properties_media_duration, InfoText.Span(it)) }
        }
    }
}

internal data class SubtitleStats(val cues: Int, val end: Duration?)

internal fun subtitleStats(lines: Sequence<String>, isAss: Boolean): SubtitleStats {
    var cues = 0
    var end: Duration? = null
    for (line in lines) {
        val time = if (isAss) {
            if (!line.startsWith("Dialogue:", true)) continue
            line.substringAfter(':').split(',').getOrNull(2)
        } else {
            if (!line.contains("-->")) continue
            line.substringAfter("-->").trim().substringBefore(' ')
        }
        cues++
        parseSubtitleTime(time ?: continue)?.let { end = end?.let { previous -> maxOf(previous, it) } ?: it }
    }
    return SubtitleStats(cues, end)
}

// «01:02:03,456» (SRT), «01:02:03.456» и «02:03.456» (VTT), «1:02:03.45» (ASS)
internal fun parseSubtitleTime(text: String): Duration? {
    val match = SUBTITLE_TIME.matchEntire(text.trim()) ?: return null
    val (hours, minutes, seconds, fraction) = match.destructured
    val millis = fraction.padEnd(3, '0').take(3).toLongOrNull() ?: 0
    return Duration.ofHours(hours.ifEmpty { "0" }.toLong())
        .plusMinutes(minutes.toLong())
        .plusSeconds(seconds.toLong())
        .plusMillis(millis)
}

private val SUBTITLE_TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
