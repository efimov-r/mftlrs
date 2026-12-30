/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ShizukuStatus

// Пункт «Рекомендаций» о Shizuku, по шагам: установить, включить в настройке, запустить (после перезагрузки телефона он
// не запущен). Есть su или выбран root — Shizuku не нужен (владелец, 2026-12-31)
internal fun shizukuRecommendation(
    access: ClosedFolderAccess,
    shizuku: ShizukuStatus,
    isSuPresent: Boolean,
): SettingsRecommendation? = when {
    access == ClosedFolderAccess.ROOT || isSuPresent -> null
    shizuku == ShizukuStatus.NOT_INSTALLED -> SettingsRecommendation.SHIZUKU_INSTALL
    access == ClosedFolderAccess.ORDINARY || shizuku == ShizukuStatus.DENIED -> SettingsRecommendation.SHIZUKU_ENABLE
    shizuku == ShizukuStatus.STOPPED -> SettingsRecommendation.SHIZUKU_START
    else -> null
}
