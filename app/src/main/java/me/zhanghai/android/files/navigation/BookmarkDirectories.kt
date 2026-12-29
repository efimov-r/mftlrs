/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.navigation

import android.content.Context
import java8.nio.file.Path
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.removeFirst
import me.zhanghai.android.files.util.valueCompat

object BookmarkDirectories {
    // Имя закладки, у которой нет своего: у корня хранилища — название хранилища (имя папки там «0», «/» или id карты), у
    // остальных — имя папки. Скрытых в панели мест хранилищ среди корней нет — они ищутся в списке хранилищ
    fun getDefaultName(path: Path, context: Context): String =
        NavigationRootMapLiveData.valueCompat[path]?.getName(context)
            ?: Settings.STORAGES.valueCompat.firstOrNull { it.path == path }?.getName(context)
            ?: path.name

    // Закладка на эту папку, если уже есть; exceptId — кроме той, которую правят
    fun findByPath(path: Path, exceptId: Long? = null): BookmarkDirectory? =
        Settings.BOOKMARK_DIRECTORIES.valueCompat.firstOrNull { it.id != exceptId && it.path == path }

    // Имена, как их видно в панели мест: и свои, и по умолчанию
    fun getNames(context: Context, exceptId: Long? = null): List<String> =
        Settings.BOOKMARK_DIRECTORIES.valueCompat.filter { it.id != exceptId }.map { it.getName(context) }

    fun add(bookmarkDirectory: BookmarkDirectory) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
            .apply { add(bookmarkDirectory) }
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }

    fun move(fromPosition: Int, toPosition: Int) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
            .apply { add(toPosition, removeAt(fromPosition)) }
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }

    // Закладки уже нет (удалили в другом окне) — менять нечего
    fun replace(bookmarkDirectory: BookmarkDirectory) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
        val index = bookmarkDirectories.indexOfFirst { it.id == bookmarkDirectory.id }
        if (index == -1) return
        bookmarkDirectories[index] = bookmarkDirectory
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }

    fun remove(bookmarkDirectory: BookmarkDirectory) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
            .apply { removeFirst { it.id == bookmarkDirectory.id } }
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }
}
