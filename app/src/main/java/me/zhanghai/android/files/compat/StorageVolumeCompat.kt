/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.compat

import android.os.storage.StorageVolume
import me.zhanghai.android.files.util.lazyReflectedMethod
import java.io.File

private val getPathMethod by lazyReflectedMethod(StorageVolume::class.java, "getPath")

// Путь тома и у неподключённого: StorageVolume.directory у него — null
val StorageVolume.pathCompat: String
    get() = getPathMethod.invoke(this) as String

val StorageVolume.pathFileCompat: File
    get() = File(pathCompat)
