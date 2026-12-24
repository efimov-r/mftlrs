/*
 * Copyright (c) 2023 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.archive

import java8.nio.file.FileSystemException
import java8.nio.file.Path

// isIncorrect: the archive has got passwords, but none of them fits this file.
class ArchivePasswordRequiredException(
    file: Path,
    reason: String?,
    val isIncorrect: Boolean
) : FileSystemException(file.toString(), null, reason)
