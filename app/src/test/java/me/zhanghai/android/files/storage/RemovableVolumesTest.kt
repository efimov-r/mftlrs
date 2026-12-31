/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemovableVolumesTest {
    private val memory = "/storage/emulated/0"
    private val card = "/storage/7D88-0C1E"

    @Test
    fun removedCard_isMissing() {
        assertTrue(isOnMissingVolume(card, listOf(memory)))
        assertTrue(isOnMissingVolume("$card/DCIM/Camera", listOf(memory)))
        assertTrue(isOnMissingVolume("$card/строка\nещё одна", listOf(memory)))
    }

    @Test
    fun connectedCard_isNotMissing() {
        assertFalse(isOnMissingVolume(card, listOf(memory, card)))
        assertFalse(isOnMissingVolume("$card/DCIM", listOf(memory, card)))
    }

    // Подключена другая карта, а путь — на прежней
    @Test
    fun anotherCard_doesNotCount() {
        assertTrue(isOnMissingVolume("$card/DCIM", listOf(memory, "/storage/1A2B-3C4D")))
    }

    @Test
    fun ntfsAndExt4_areVolumesToo() {
        assertTrue(isOnMissingVolume("/storage/01D9A4C2B7E3F680/Фото", listOf(memory)))
        assertTrue(isOnMissingVolume("/storage/0a1b2c3d-1234-5678-9abc-0123456789ab", listOf(memory)))
    }

    // Обычная папка с похожим местом: удалили — «Папка не найдена», а не «карта не подключена»
    @Test
    fun otherFolders_areNotVolumes() {
        assertFalse(isOnMissingVolume(memory, emptyList()))
        assertFalse(isOnMissingVolume("$memory/7D88-0C1E", listOf(memory)))
        assertFalse(isOnMissingVolume("/storage", listOf(memory)))
        assertFalse(isOnMissingVolume("/storage/self/primary", listOf(memory)))
        assertFalse(isOnMissingVolume("/storage/7D88-0C1E-copy", listOf(memory)))
        assertFalse(isOnMissingVolume("/data/local/tmp", listOf(memory)))
    }
}
