/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

enum class FileJobPasswordAction {
    CONTINUE, // пароль подошёл и уже у архива
    SKIP, // все файлы этого архива, к которым нет пароля
    STOP, // вся операция
}
