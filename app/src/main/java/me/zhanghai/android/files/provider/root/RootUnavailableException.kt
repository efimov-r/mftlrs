/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.root

import me.zhanghai.android.files.provider.remote.RemoteFileSystemException

// Root-процесс не запустился (нет su или Shizuku, отказ, таймаут): по типу, а не по тексту, — понятная причина ошибки
// (FileError)
class RootUnavailableException(cause: RemoteFileSystemException) : RemoteFileSystemException(cause.message, cause)
