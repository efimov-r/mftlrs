/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import me.zhanghai.android.files.log.Logger

private val log = Logger("Util")

fun PackageManager.getPermissionInfoOrNull(permissionName: String, flags: Int): PermissionInfo? =
    try {
        getPermissionInfo(permissionName, flags)
    } catch (e: PackageManager.NameNotFoundException) {
        log.d(e) { "Разрешение не найдено" }
        null
    }
