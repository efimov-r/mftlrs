/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.Intent
import android.os.Parcelable
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.takeIfNotEmpty

abstract class Storage : Parcelable {
    abstract val id: Long

    open val iconRes: Int
        @DrawableRes
        get() = R.drawable.directory_icon_white_24dp

    abstract val customName: String?

    abstract fun getDefaultName(context: Context): String

    fun getName(context: Context): String = customName?.takeIfNotEmpty() ?: getDefaultName(context)

    abstract val description: String

    abstract val path: Path?

    open val linuxPath: String? = null

    abstract val isVisible: Boolean // показывать в панели мест

    // Добавлено пользователем — можно удалить. Встроенные (Root, память, внешнее хранилище, Android/data и obb) — только
    // скрыть
    open val isRemovable: Boolean
        get() = true

    open fun createIntent(): Intent? = null

    // Параметры подключения сервера — его прежняя форма
    open fun createConnectionSettingsIntent(): Intent? = null

    // Та же запись с другими именем и видимостью
    abstract fun withSettings(customName: String?, isVisible: Boolean): Storage
}
