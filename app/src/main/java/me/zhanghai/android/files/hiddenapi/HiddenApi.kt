/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.hiddenapi

object HiddenApi {
    fun disableHiddenApiChecks() {
        System.loadLibrary("hiddenapi")
    }
}
