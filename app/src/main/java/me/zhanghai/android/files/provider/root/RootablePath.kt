/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.root

import java8.nio.file.Path
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import java.io.IOException

interface RootablePath {
    fun isRootRequired(isAttributeAccess: Boolean): Boolean
}

// Папка, список которой обычным доступом не прочитать: Android/data, Android/obb, всё вне хранилищ; и архив оттуда
val Path.isInClosedFolder: Boolean
    get() = (this as? RootablePath)?.isRootRequired(false) == true

// Через Shizuku или root — только закрытые папки: в общей памяти в том процессе не работает MediaScanner
private val isClosedFolderAccessOrdinary: Boolean
    get() = isRunningAsRoot || Settings.CLOSED_FOLDER_ACCESS.valueCompat == ClosedFolderAccess.ORDINARY

@Throws(IOException::class)
fun <T, R> callRootable(
    path: Path,
    isAttributeAccess: Boolean,
    localObject: T,
    rootObject: T, block: T.() -> R
): R {
    path as? RootablePath ?: throw IllegalArgumentException("$path is not a RootablePath")
    val isLocal = isClosedFolderAccessOrdinary || !path.isRootRequired(isAttributeAccess)
    return if (isLocal) localObject.block() else rootObject.block()
}

@Throws(IOException::class)
fun <T, R> callRootable(
    path1: Path,
    path2: Path,
    isAttributeAccess: Boolean,
    localObject: T,
    rootObject: T,
    block: T.() -> R
): R {
    path1 as? RootablePath ?: throw IllegalArgumentException("$path1 is not a RootablePath")
    path2 as? RootablePath ?: throw IllegalArgumentException("$path2 is not a RootablePath")
    val isLocal = isClosedFolderAccessOrdinary ||
        !path1.isRootRequired(isAttributeAccess) && !path2.isRootRequired(isAttributeAccess)
    return if (isLocal) localObject.block() else rootObject.block()
}
