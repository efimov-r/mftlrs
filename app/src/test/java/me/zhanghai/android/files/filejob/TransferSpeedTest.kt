/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferSpeedTest {
    private val mb = 1_000_000L

    // 10 MB/s from t = 0, a sample every 200 ms, as the copy progress listener reports.
    private fun TransferSpeed.steady(fromMillis: Long, toMillis: Long, bytesPerSecond: Long) {
        var t = fromMillis + 200
        while (t <= toMillis) {
            add(bytesPerSecond / 5, t)
            t += 200
        }
    }

    @Test
    fun warmUp_noSpeedFirst3Seconds() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 3_000, 10 * mb)
        assertNull(speed.bytesPerSecond(2_900))
        assertNull(speed.remainingMillis(100 * mb, 2_900))
        assertEquals(10 * mb, speed.bytesPerSecond(3_000))
    }

    @Test
    fun remaining_fromSpeed() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 4_000, 10 * mb)
        assertEquals(6_000L, speed.remainingMillis(60 * mb, 4_000))
        assertNull(speed.remainingMillis(0, 4_000))
    }

    @Test
    fun window_followsSlowdown() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 10_000, 20 * mb)
        speed.steady(10_000, 20_000, 2 * mb)
        // Only the last 5 s count: the fast start is forgotten.
        assertEquals(2 * mb, speed.bytesPerSecond(20_000))
    }

    @Test
    fun stall_speedFallsAndIdleGrows() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 5_000, 10 * mb)
        assertEquals(0L, speed.idleMillis(5_000))
        assertEquals(12_000L, speed.idleMillis(17_000))
        assertEquals(0L, speed.bytesPerSecond(17_000))
        assertNull(speed.remainingMillis(10 * mb, 17_000))
    }

    @Test
    fun betweenFiles_notIdle() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 1_000, 10 * mb)
        speed.onTransferEnd(1_000)
        assertFalse(speed.isTransferring)
        assertEquals(0L, speed.idleMillis(60_000))
        speed.onTransferStart(1_050)
        assertTrue(speed.isTransferring)
        assertEquals(10L, speed.idleMillis(1_060))
    }

    @Test
    fun shortBreakBetweenFiles_keepsMeasurement() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 4_000, 10 * mb)
        speed.onTransferEnd(4_000)
        speed.onTransferStart(4_100)
        // No new warm-up: still measured.
        assertTrue(speed.bytesPerSecond(4_100)!! > 0)
    }

    @Test
    fun longBreak_dialog_startsAnew() {
        val speed = TransferSpeed()
        speed.onTransferStart(0)
        speed.steady(0, 4_000, 10 * mb)
        speed.onTransferEnd(4_000)
        // A conflict dialog waited for a minute.
        speed.onTransferStart(64_000)
        assertNull(speed.bytesPerSecond(65_000))
        speed.steady(64_000, 68_000, 5 * mb)
        assertEquals(5 * mb, speed.bytesPerSecond(68_000))
    }

    @Test
    fun roundedDuration() {
        assertEquals(RoundedDuration(0, 0, 1), RoundedDuration.of(0))
        assertEquals(RoundedDuration(0, 0, 6), RoundedDuration.of(5_200))
        assertEquals(RoundedDuration(0, 0, 59), RoundedDuration.of(59_000))
        assertEquals(RoundedDuration(0, 1, 0), RoundedDuration.of(60_000))
        assertEquals(RoundedDuration(0, 1, 0), RoundedDuration.of(89_000))
        assertEquals(RoundedDuration(0, 2, 0), RoundedDuration.of(90_000))
        assertEquals(RoundedDuration(0, 59, 0), RoundedDuration.of(3_569_000))
        assertEquals(RoundedDuration(1, 0, 0), RoundedDuration.of(3_570_000))
        assertEquals(RoundedDuration(1, 10, 0), RoundedDuration.of(4_200_000))
    }
}
