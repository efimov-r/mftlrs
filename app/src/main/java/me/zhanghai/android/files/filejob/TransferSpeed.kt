/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

/**
 * Speed of a file job over the last [windowMillis], the remaining time from it and how long no data has come.
 *
 * Bytes are counted only while a file is being transferred, between [onTransferStart] and [onTransferEnd]; a longer
 * break between files (a conflict or error dialog) starts the measurement anew, so the time spent waiting for people
 * doesn't drag the speed down. Called from the job thread and read from the notification ticker, hence synchronized.
 */
class TransferSpeed(
    private val windowMillis: Long = 5_000,
    // No speed and remaining time until the measurement has run this long: the first figures jump around.
    private val warmUpMillis: Long = 3_000,
    // A break between files longer than this starts the measurement anew.
    private val pauseMillis: Long = 2_000
) {
    private class Sample(val timeMillis: Long, val bytes: Long)

    // Oldest first; the first sample is at or before the start of the window and serves as the baseline.
    private val samples = ArrayDeque<Sample>()
    private var bytes = 0L
    private var startMillis = -1L
    // Last time data came or a file transfer started or ended.
    private var lastActivityMillis = 0L

    var isTransferring = false
        @Synchronized get
        private set

    @Synchronized
    fun onTransferStart(nowMillis: Long) {
        if (startMillis < 0 || nowMillis - lastActivityMillis > pauseMillis) {
            samples.clear()
            samples.addLast(Sample(nowMillis, bytes))
            startMillis = nowMillis
        }
        lastActivityMillis = nowMillis
        isTransferring = true
    }

    @Synchronized
    fun onTransferEnd(nowMillis: Long) {
        lastActivityMillis = nowMillis
        isTransferring = false
    }

    @Synchronized
    fun add(size: Long, nowMillis: Long) {
        if (startMillis < 0) {
            onTransferStart(nowMillis)
        }
        if (size <= 0) {
            return
        }
        bytes += size
        lastActivityMillis = nowMillis
        samples.addLast(Sample(nowMillis, bytes))
        trim(nowMillis)
    }

    /** Bytes per second over the last [windowMillis], or null while warming up. */
    @Synchronized
    fun bytesPerSecond(nowMillis: Long): Long? {
        if (startMillis < 0 || nowMillis - startMillis < warmUpMillis) {
            return null
        }
        trim(nowMillis)
        val baseline = samples.first()
        val elapsedMillis = nowMillis - baseline.timeMillis
        if (elapsedMillis <= 0) {
            return null
        }
        return (bytes - baseline.bytes) * 1000 / elapsedMillis
    }

    /** Time left for [remainingBytes] at the current speed, or null when it can't be told. */
    @Synchronized
    fun remainingMillis(remainingBytes: Long, nowMillis: Long): Long? {
        if (remainingBytes <= 0) {
            return null
        }
        val bytesPerSecond = bytesPerSecond(nowMillis)?.takeIf { it > 0 } ?: return null
        return remainingBytes * 1000 / bytesPerSecond
    }

    /** How long no data has come while a file is being transferred; 0 between files. */
    @Synchronized
    fun idleMillis(nowMillis: Long): Long = if (isTransferring) nowMillis - lastActivityMillis else 0

    private fun trim(nowMillis: Long) {
        val windowStartMillis = nowMillis - windowMillis
        while (samples.size >= 2 && samples[1].timeMillis <= windowStartMillis) {
            samples.removeFirst()
        }
    }
}

/** A duration rounded for people: seconds under a minute, minutes under an hour, then hours and minutes. */
data class RoundedDuration(val hours: Long, val minutes: Long, val seconds: Long) {
    companion object {
        fun of(millis: Long): RoundedDuration {
            val totalSeconds = ((millis + 999) / 1000).coerceAtLeast(1)
            if (totalSeconds < 60) {
                return RoundedDuration(0, 0, totalSeconds)
            }
            val totalMinutes = (totalSeconds + 30) / 60
            return if (totalMinutes < 60) {
                RoundedDuration(0, totalMinutes, 0)
            } else {
                RoundedDuration(totalMinutes / 60, totalMinutes % 60, 0)
            }
        }
    }
}
