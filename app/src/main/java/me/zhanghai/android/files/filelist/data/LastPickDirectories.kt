/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import android.content.Context
import androidx.core.content.edit
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.File

// Последняя папка выбора для другого приложения: своя у каждого вызывающего приложения, отдельно «открыть» и
// «сохранить». Только папки памяти устройства: сеть на старте проверять долго, архив мог измениться. Путь —
// строкой, не Parcel: правка классов не сбросит значения (gotchas.md, «Настройки хранятся как Parcel»)
object LastPickDirectories {
    private const val PREFERENCES_NAME = "last_pick_directories"

    private val preferences by lazy { application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }

    // null — не запоминали, папки больше нет или к ней нет доступа
    fun get(callingPackage: String?, mode: PickOptions.Mode): Path? {
        val directory = preferences.getString(key(callingPackage, mode), null) ?: return null
        if (!File(directory).isDirectory) return null // java.io, а не java8.nio: проверка не уйдёт в root-процесс

        return Paths.get(directory)
    }

    fun put(callingPackage: String?, mode: PickOptions.Mode, directory: Path) {
        if (!directory.isLinuxPath) return

        preferences.edit { putString(key(callingPackage, mode), directory.toString()) }
    }

    // Пакет неизвестен, если запустили без ожидания результата (`adb shell am start`) — тогда общая запись
    private fun key(callingPackage: String?, mode: PickOptions.Mode): String {
        val kind = if (mode == PickOptions.Mode.CREATE_FILE) "save" else "open"
        return "$kind:${callingPackage.orEmpty()}"
    }
}
