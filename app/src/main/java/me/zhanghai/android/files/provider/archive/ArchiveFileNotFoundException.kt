/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive

import java8.nio.file.NoSuchFileException
import java8.nio.file.Path

// Нет самого файла архива, а не записи в нём: архив удалили или переименовали, пока открыта папка внутри. От
// NoSuchFileException: для остального кода путь просто не найден
class ArchiveFileNotFoundException(val archiveFile: Path, cause: Throwable) :
    NoSuchFileException(archiveFile.toString()) {
    init {
        initCause(cause)
    }
}
