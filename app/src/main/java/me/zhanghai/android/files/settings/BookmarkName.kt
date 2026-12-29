/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import androidx.annotation.StringRes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.util.asFileNameOrNull
import me.zhanghai.android.files.util.showToast

private const val ROOT_NAME = "/" // корень, у которого нет хранилища (сервер удалён)

// Почему с таким именем закладку не сохранить; null — имя годится. name — уже без пробелов по краям, otherNames — имена
// остальных закладок. Правило — как у имён файлов; имя по умолчанию годится и со «/»: название сервера с папкой —
// «nas.local/Photos»
@StringRes
internal fun bookmarkNameError(name: String, defaultName: String, otherNames: Collection<String>): Int? {
    val isDefault = name == defaultName && name != ROOT_NAME
    return when {
        name.isEmpty() -> R.string.navigation_bookmark_directory_name_error_empty
        !isDefault && name.asFileNameOrNull() == null -> R.string.navigation_bookmark_directory_name_error_invalid
        name in otherNames -> R.string.navigation_bookmark_directory_name_error_exists
        else -> null
    }
}

// Имя как по умолчанию — своего у закладки нет: название хранилища сменится — сменится и её
internal fun customBookmarkName(name: String, defaultName: String): String? = name.takeIf { it != defaultName }

// Второй закладки на ту же папку не бывает (владелец, 2026-12-29): вместо неё — тост с именем той, что есть
internal fun Context.showBookmarkExistsToast(existing: BookmarkDirectory) {
    showToast(getString(R.string.navigation_add_bookmark_directory_exists_format, existing.getName(this)))
}
