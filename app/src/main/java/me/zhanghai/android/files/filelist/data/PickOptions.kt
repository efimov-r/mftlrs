/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import java8.nio.file.Path
import me.zhanghai.android.files.file.MimeType

class PickOptions(
    val mode: Mode,
    val fileName: String?,
    val readOnly: Boolean,
    val mimeTypes: List<MimeType>,
    val localOnly: Boolean,
    val allowMultiple: Boolean,
    val sameStorageAs: Path? = null, // выбирать только в хранилище этого пути (цель ссылки); null — где угодно
) {
    enum class Mode {
        OPEN_FILE,
        CREATE_FILE,
        OPEN_DIRECTORY,
        OPEN_ANY, // файл или папка: цель новой ссылки
    }

    fun isStorageAllowed(path: Path): Boolean = sameStorageAs == null || path.fileSystem == sameStorageAs.fileSystem
}
