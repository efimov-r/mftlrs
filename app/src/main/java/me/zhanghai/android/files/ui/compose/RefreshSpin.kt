/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import kotlin.math.ceil
import kotlin.math.min

private const val TURN_MILLIS = 1_000f // полная скорость — оборот в секунду
private const val SPIN_UP_MILLIS = 300f // разгон с места до полной скорости
private const val SPIN_DOWN_MILLIS = 500f // торможение с полной скорости
private const val MAX_FRAME_MILLIS = 50f // после паузы (экран свёрнут) — не прыжок, а один обычный шаг

private const val MAX_SPEED = 360f / TURN_MILLIS // градусов в мс
private const val ACCELERATION = MAX_SPEED / SPIN_UP_MILLIS
private const val DECELERATION = MAX_SPEED / SPIN_DOWN_MILLIS
private const val BRAKING_ANGLE = MAX_SPEED * MAX_SPEED / (2 * DECELERATION) // путь торможения с полной скорости

/**
 * Вращение значка «Обновить» ([MftlrsRefreshButton]) по кадрам, без Compose: работа идёт ([start]) — разгон с места до
 * оборота в секунду; кончилась ([finish]) — докручивает и тормозит до ближайшего полного оборота, встаёт ровно в
 * исходное положение; хоть один оборот — всегда. Новая работа во время торможения — разгон с той же скорости и того же
 * места, без скачка. Unit-тест — RefreshSpinTest
 */
internal class RefreshSpin {
    var angle = 0f // по часовой; стоит — 0
        private set
    var isSpinning = false
        private set
    private var velocity = 0f // градусов в мс
    private var stopAngle = Float.NaN // где встать (кратно 360) — работа кончилась
    private var lastFrameNanos = 0L // 0 — кадров ещё не было

    fun start() {
        isSpinning = true
        stopAngle = Float.NaN
    }

    fun finish() {
        if (!isSpinning || !stopAngle.isNaN()) return
        stopAngle = ceil((angle + BRAKING_ANGLE) / 360f) * 360f
    }

    // Кадр со временем frameNanos; false — встал
    fun onFrame(frameNanos: Long): Boolean {
        if (!isSpinning) return false
        val last = lastFrameNanos
        lastFrameNanos = frameNanos
        if (last == 0L) return true
        step(min((frameNanos - last) / 1_000_000f, MAX_FRAME_MILLIS))
        return isSpinning
    }

    private fun step(millis: Float) {
        val stop = stopAngle
        if (stop.isNaN()) {
            accelerate(millis)
            if (angle >= 360f) angle -= 360f
            return
        }
        val remaining = stop - angle
        if (velocity > 0f && velocity * velocity / (2 * DECELERATION) >= remaining) {
            // Равномерное торможение ровно до stop
            if (millis >= 2 * remaining / velocity) {
                rest()
                return
            }
            val newVelocity = velocity - velocity * velocity / (2 * remaining) * millis
            angle += (velocity + newVelocity) / 2 * millis
            velocity = newVelocity
        } else {
            accelerate(millis)
            if (angle >= stop) rest()
        }
    }

    private fun accelerate(millis: Float) {
        val newVelocity = min(velocity + ACCELERATION * millis, MAX_SPEED)
        angle += (velocity + newVelocity) / 2 * millis
        velocity = newVelocity
    }

    private fun rest() {
        angle = 0f
        velocity = 0f
        isSpinning = false
        stopAngle = Float.NaN
        lastFrameNanos = 0L
    }
}
