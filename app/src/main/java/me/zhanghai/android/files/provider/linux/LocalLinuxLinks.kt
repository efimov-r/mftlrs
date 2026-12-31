/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import android.system.OsConstants
import java8.nio.file.Path
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.storage.isOnMissingVolume
import me.zhanghai.android.files.util.isMounted
import me.zhanghai.android.files.util.valueCompat

// Ссылки локальной ФС для главного экрана: системные вызовы в своём процессе, без root-процесса — проверка не будит root
// и Shizuku. Нет доступа — ответа нет. Вызывать не в главном потоке

// Сам путь — символическая ссылка (lstat); не локальный путь (путь в архиве — тоже) или нет доступа — false
fun Path.isLocalSymbolicLink(): Boolean {
    if (this !is LinuxPath) return false
    return try {
        OsConstants.S_ISLNK(Syscall.lstat(toByteString()).st_mode)
    } catch (e: SyscallException) {
        false
    }
}

// Реальный путь без ссылок (realpath); null — не локальный путь или не вышло
fun Path.localRealPathOrNull(): Path? {
    if (this !is LinuxPath) return null
    return try {
        getFileSystem().getPath(Syscall.realpath(toByteString()))
    } catch (e: SyscallException) {
        null
    }
}

// Локальный путь вне томов хранилищ (память, SD, USB), который на деле ведёт внутрь тома (/sdcard/…), — путь в томе;
// иначе null. Списка системных ссылок нет: решает realpath
fun Path.storageVolumeRealPathOrNull(): Path? {
    if (this !is LinuxPath || isInStorageVolume) return null
    return localRealPathOrNull()?.takeIf { it != this && it.isInStorageVolume }
}

// Путь внутри одного из томов хранилищ — по строке пути, без обращения к ФС
val Path.isInStorageVolume: Boolean
    get() {
        if (this !is LinuxPath) return false
        val file = toFile()
        return StorageVolumeListLiveData.valueCompat.any { file.startsWith(it.pathFileCompat) }
    }

// Путь на карте памяти или флешке, которая не подключена, — по строке пути и списку томов, без обращения к ФС
val Path.isOnMissingVolume: Boolean
    get() = this is LinuxPath && isOnMissingVolume(
        path = toString(),
        mountedVolumes = StorageVolumeListLiveData.valueCompat.filter { it.isMounted }.map { it.pathCompat },
    )
