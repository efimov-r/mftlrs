/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import android.net.Uri
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.log.Logger

private val log = Logger("Util")

fun Uri.takePersistablePermission(modeFlags: Int): Boolean =
    try {
        contentResolver.takePersistableUriPermission(this, modeFlags)
        true
    } catch (e: SecurityException) {
        log.w(e) { "Постоянный доступ к $this не получен" }
        false
    }

fun Uri.releasePersistablePermission(modeFlags: Int): Boolean =
    try {
        contentResolver.releasePersistableUriPermission(this, modeFlags)
        true
    } catch (e: SecurityException) {
        log.w(e) { "Постоянный доступ к $this не отпущен" }
        false
    }
