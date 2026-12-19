/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Последнее не-null [value]. Объект страницы удалили (хранилище — её же кнопкой), а она ещё уходит (~0,3 с) и строится
 * заново: показывает его, каким он был, а не пустоту. Такая страница сама уходит и, пока держит удалённое, касаний не
 * принимает — действия с ним упали бы (gotchas.md, «Уходящее окно перестраивается…»)
 */
@Composable
fun <T : Any> rememberMftlrsLastNonNull(value: T?): T? {
    val holder = remember { LastValue<T>() }
    if (value != null) holder.value = value
    return holder.value
}

private class LastValue<T : Any> {
    var value: T? = null
}
