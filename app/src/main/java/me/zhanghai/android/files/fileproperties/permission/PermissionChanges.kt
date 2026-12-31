/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.permission

import java8.nio.file.Path
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.RootablePath
import me.zhanghai.android.files.provider.sftp.isSftpPath
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.util.valueCompat

// Где лежит файл — от этого зависит, что в «Разрешениях» можно менять
internal enum class PermissionPlace {
    SHARED_MEMORY, // память, SD, USB: смена проходит без ошибки, но ничего не меняет (FUSE)
    CLOSED_FOLDER, // Android/data, Android/obb, всё вне хранилищ
    OWN_FOLDER, // данные самого mftlrs
    ARCHIVE,
    SERVER, // SFTP: у остальных серверов прав нет
}

// Как выбирать владельца и группу
internal enum class PrincipalChoice {
    NONE,
    LIST, // пользователи и приложения этого телефона
    NUMBER, // на сервере свои пользователи, а SFTP отдаёт только их номера
}

internal data class PermissionChanges(
    val principal: PrincipalChoice,
    val isModeChangeable: Boolean,
    val isSeLinuxContextChangeable: Boolean,
)

internal val Path.permissionPlace: PermissionPlace
    get() = when {
        isArchivePath -> PermissionPlace.ARCHIVE
        !isLinuxPath -> PermissionPlace.SERVER
        // Как в RootablePosixFileAttributeView: сама Android/data — ещё общая память, закрыто то, что внутри
        (this as RootablePath).isRootRequired(isAttributeAccess = true) -> PermissionPlace.CLOSED_FOLDER
        isInStorageVolume -> PermissionPlace.SHARED_MEMORY
        else -> PermissionPlace.OWN_FOLDER
    }

private val Path.isInStorageVolume: Boolean
    get() {
        val file = toFile()
        return StorageVolumeListLiveData.valueCompat.any { file.startsWith(it.pathFileCompat) }
    }

// Нажимается только то, что можно изменить (владелец, 2026-12-31). Владельца и контекст SELinux без root не сменить,
// группу — почти никогда. Работает ли root, заранее не проверяем: не вышло — обычная ошибка операции. У ссылки — ничего:
// в строках права цели, а операция меняет саму ссылку, и «ОК» выглядел бы как «ничего не изменилось»
internal fun permissionChanges(
    place: PermissionPlace,
    access: ClosedFolderAccess,
    isSymbolicLink: Boolean,
): PermissionChanges {
    val isRoot = place == PermissionPlace.CLOSED_FOLDER && access == ClosedFolderAccess.ROOT
    return PermissionChanges(
        principal = when {
            isSymbolicLink -> PrincipalChoice.NONE
            isRoot -> PrincipalChoice.LIST
            place == PermissionPlace.SERVER -> PrincipalChoice.NUMBER
            else -> PrincipalChoice.NONE
        },
        isModeChangeable = !isSymbolicLink && place != PermissionPlace.SHARED_MEMORY && place != PermissionPlace.ARCHIVE,
        isSeLinuxContextChangeable = isRoot && !isSymbolicLink,
    )
}

// Номер пользователя или группы; не число или больше, чем читает sshj, — null
internal fun parsePrincipalId(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it >= 0 }
