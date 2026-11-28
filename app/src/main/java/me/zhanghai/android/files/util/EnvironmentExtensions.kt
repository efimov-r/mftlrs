/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import kotlin.reflect.KClass

// minSdk 30: «Доступ ко всем файлам» есть всегда. Без экрана — только Android TV 11–12, его mftlrs не поддерживает
fun KClass<Environment>.createManageAppAllFilesAccessPermissionIntent(packageName: String): Intent =
    Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.fromParts("package", packageName, null)
    )
