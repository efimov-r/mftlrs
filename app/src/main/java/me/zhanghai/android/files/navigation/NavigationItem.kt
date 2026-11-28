/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.navigation

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import me.zhanghai.android.files.ui.page.MftlrsPage

abstract class NavigationItem {
    abstract val id: Long

    @get:DrawableRes
    abstract val iconRes: Int?

    abstract fun getTitle(context: Context): String

    open fun getSubtitle(context: Context): String? = null

    open fun isChecked(listener: Listener): Boolean = false

    abstract fun onClick(listener: Listener)

    // TODO(mftlrs): temporary pencil button in the navigation list, until a proper edit UI.
    open val isEditable: Boolean
        get() = false

    open fun onEdit(listener: Listener) {}

    interface Listener {
        val currentPath: Path
        fun navigateTo(path: Path)
        fun navigateToRoot(path: Path)
        fun launchIntent(intent: Intent)
        // Opens the page in the stack of places, on top of the list of places.
        fun openPage(page: MftlrsPage)
        fun closeNavigationDrawer()
    }
}
