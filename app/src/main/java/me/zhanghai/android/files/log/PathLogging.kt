/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.log

import android.net.Uri
import java8.nio.file.Path
import me.zhanghai.android.files.provider.linux.isLinuxPath

// Путь для журнала: локальный — как есть, остальные (архив, сервер, SAF) — URI без %-кодирования
fun Path?.toLogString(): String = when {
    this == null -> "—"
    isLinuxPath -> toString()
    else -> runCatching { Uri.decode(toUri().toString()) }.getOrElse { toString() }
}
