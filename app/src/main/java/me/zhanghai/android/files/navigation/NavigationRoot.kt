/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.navigation

import android.content.Context
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.StorageSpace

// A storage root: the first breadcrumb (as an icon) and the title of the main screen with its free
// space below.
interface NavigationRoot {
    val path: Path

    @get:DrawableRes
    val iconRes: Int

    fun getName(context: Context): String

    // Whether the storage reports its space; FTP, SMB without a share and others don't.
    val hasSpace: Boolean

    // Blocking; throws if the space couldn't be read, null if the storage doesn't report it.
    @Throws(Exception::class)
    fun readSpace(): StorageSpace?
}
