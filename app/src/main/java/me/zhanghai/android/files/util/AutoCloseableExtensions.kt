/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import me.zhanghai.android.files.log.Logger

private val log = Logger("Util")

fun AutoCloseable.closeSafe() {
    try {
        close()
    } catch (e: Exception) {
        log.d(e) { "Не закрыт ${javaClass.name}" }
    }
}
