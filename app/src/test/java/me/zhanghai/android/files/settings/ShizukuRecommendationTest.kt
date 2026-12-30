/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ShizukuStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShizukuRecommendationTest {
    private fun recommendation(access: ClosedFolderAccess, shizuku: ShizukuStatus): SettingsRecommendation? =
        shizukuRecommendation(access, shizuku, isSuPresent = false)

    @Test
    fun ordinary_installThenEnable() {
        val access = ClosedFolderAccess.ORDINARY
        assertEquals(SettingsRecommendation.SHIZUKU_INSTALL, recommendation(access, ShizukuStatus.NOT_INSTALLED))
        // Запускать предлагаем, только если Shizuku выбран
        assertEquals(SettingsRecommendation.SHIZUKU_ENABLE, recommendation(access, ShizukuStatus.STOPPED))
        assertEquals(SettingsRecommendation.SHIZUKU_ENABLE, recommendation(access, ShizukuStatus.RUNNING))
    }

    @Test
    fun shizuku_onlyWhatIsMissing() {
        val access = ClosedFolderAccess.SHIZUKU
        assertNull(recommendation(access, ShizukuStatus.RUNNING))
        assertNull(recommendation(access, ShizukuStatus.STARTING))
        assertEquals(SettingsRecommendation.SHIZUKU_START, recommendation(access, ShizukuStatus.STOPPED))
        assertEquals(SettingsRecommendation.SHIZUKU_ENABLE, recommendation(access, ShizukuStatus.DENIED))
        assertEquals(SettingsRecommendation.SHIZUKU_INSTALL, recommendation(access, ShizukuStatus.NOT_INSTALLED))
    }

    @Test
    fun root_needsNoShizuku() {
        for (shizuku in ShizukuStatus.entries) {
            assertNull(recommendation(ClosedFolderAccess.ROOT, shizuku))
            for (access in ClosedFolderAccess.entries) {
                assertNull(shizukuRecommendation(access, shizuku, isSuPresent = true))
            }
        }
    }
}
