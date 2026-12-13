/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

// Где начинать выбор файла или папки для другого приложения. SUGGESTED — подсказанная им папка, нет — последняя, нет —
// «Папка по умолчанию»; LAST — без подсказки. Порядковый номер — значение в настройках и номер подписи в
// settings_pick_start_directory_entries
enum class PickStartDirectory {
    SUGGESTED,
    LAST,
}
