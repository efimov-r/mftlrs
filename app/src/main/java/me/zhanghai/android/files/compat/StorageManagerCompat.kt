/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.compat

import android.os.Handler
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import java.io.IOException

@Throws(IOException::class)
fun StorageManager.openProxyFileDescriptorCompat(
    mode: Int,
    callback: ProxyFileDescriptorCallbackCompat,
    handler: Handler
): ParcelFileDescriptor =
    openProxyFileDescriptor(mode, callback.toProxyFileDescriptorCallback(), handler)
