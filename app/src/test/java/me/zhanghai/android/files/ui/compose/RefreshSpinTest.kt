/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshSpinTest {
    private val spin = RefreshSpin()
    private var nanos = 1_000_000_000L

    // Кадры по 16 мс; углы после каждого
    private fun frames(millis: Int): List<Float> =
        List(millis / FRAME_MILLIS) {
            nanos += FRAME_MILLIS * 1_000_000L
            spin.onFrame(nanos)
            spin.angle
        }

    // Сколько кадров до остановки, углы до неё
    private fun framesUntilStop(): List<Float> {
        val angles = mutableListOf<Float>()
        while (spin.isSpinning && angles.size < 1_000) angles += frames(FRAME_MILLIS)
        return angles
    }

    private fun step(from: Float, to: Float): Float = (to - from + 360f) % 360f

    @Test
    fun shortWork_turnsOnceAndStopsAtStart() {
        spin.start()
        spin.finish()

        val angles = framesUntilStop()

        assertFalse(spin.isSpinning)
        assertEquals(0f, spin.angle)
        assertTrue(angles.dropLast(1).max() > 350f) // почти полный оборот перед остановкой
        assertTrue(angles.size * FRAME_MILLIS <= 2_000)
    }

    @Test
    fun longWork_stopsAtFullTurnWithoutGoingBack() {
        spin.start()
        frames(2_370)
        spin.finish()

        val angles = framesUntilStop()

        assertFalse(spin.isSpinning)
        assertEquals(0f, spin.angle)
        val beforeStop = angles.dropLast(1)
        assertTrue(beforeStop.zipWithNext().all { (a, b) -> b >= a }) // торможение — только вперёд
        assertTrue(angles.size * FRAME_MILLIS <= 1_600) // не больше оборота и торможения
    }

    @Test
    fun workAgainWhileBraking_speedsUpFromCurrentSpeed() {
        spin.start()
        frames(1_000)
        spin.finish()
        var angles = frames(FRAME_MILLIS * 2)
        val fullStep = step(angles[0], angles[1])
        while (step(angles[angles.size - 2], angles.last()) > fullStep * 0.7f) angles = angles + frames(FRAME_MILLIS)
        val brakingStep = step(angles[angles.size - 2], angles.last())

        spin.start()
        val next = frames(FRAME_MILLIS).single()

        val nextStep = step(angles.last(), next)
        assertTrue(nextStep >= brakingStep && nextStep <= brakingStep + 0.5f) // без скачка скорости
        frames(3_000)
        assertTrue(spin.isSpinning)
    }

    @Test
    fun pauseBetweenFrames_isOneOrdinaryStep() {
        spin.start()
        frames(1_000)
        val before = spin.angle

        nanos += 5_000_000_000L // экран был свёрнут
        spin.onFrame(nanos)

        assertTrue(step(before, spin.angle) <= 360f / 1_000f * 50f + 0.01f)
    }

    private companion object {
        const val FRAME_MILLIS = 16
    }
}
