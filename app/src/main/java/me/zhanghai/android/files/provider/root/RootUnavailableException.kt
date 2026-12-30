/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.root

import me.zhanghai.android.files.provider.remote.RemoteFileSystemException

// Закрытая папка не открылась выбранным путём (ClosedFolderAccess): причина — problem, а не текст; по ней понятная ошибка
// (FileError) и кнопка на экране
class RootUnavailableException(
    val problem: ClosedFolderProblem,
    cause: Throwable? = null,
) : RemoteFileSystemException(if (cause != null) "$problem: $cause" else problem.name, cause)
