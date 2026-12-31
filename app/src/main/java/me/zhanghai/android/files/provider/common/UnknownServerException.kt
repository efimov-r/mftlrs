/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.IOException

// Соединиться нечем: сервера с таким адресом и логином среди хранилищ нет — его удалили, а закладка, ярлык или открытая
// папка остались. authority — Authority клиента
class UnknownServerException(authority: Any) : IOException("No server in storages for $authority")
