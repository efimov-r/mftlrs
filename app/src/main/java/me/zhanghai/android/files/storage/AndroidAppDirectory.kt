/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.annotation.StringRes
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.provider.document.resolver.ExternalStorageProviderHacks
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.isInClosedFolder
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.createDocumentsUiViewDirectoryIntent
import me.zhanghai.android.files.util.valueCompat

// Android/data и Android/obb — постоянные записи: удалить нельзя, по умолчанию скрыты. С Android 11 папки закрыты для
// приложений: внутри mftlrs — через Shizuku или root, если выбраны в настройках (ClosedFolderAccess), или напрямую (obb —
// с разрешением на установку приложений), иначе — в системных «Файлах» (getAccess)
@Parcelize
data class AndroidAppDirectory(
    val type: Type,
    override val customName: String?,
    override val isVisible: Boolean,
    override val isInSystemPicker: Boolean,
) : Storage() {
    override val id: Long
        get() = "AndroidAppDirectory${type.name}".hashCode().toLong()

    override fun getDefaultName(context: Context): String = context.getString(type.nameRes)

    override val description: String
        get() = linuxPath

    override val path: Path?
        get() = null // куда вести, решает getAccess при тапе

    override val linuxPath: String
        @Suppress("DEPRECATION")
        get() = Environment.getExternalStoragePublicDirectory(type.relativePath).path

    val directoryPath: Path
        get() = Paths.get(linuxPath)

    override val isRemovable: Boolean
        get() = false

    override fun createIntent(): Intent = type.documentUri.createDocumentsUiViewDirectoryIntent()

    override fun withSettings(
        customName: String?,
        isVisible: Boolean,
        isInSystemPicker: Boolean,
    ): AndroidAppDirectory =
        copy(customName = customName, isVisible = isVisible, isInSystemPicker = isInSystemPicker)

    // Каким путём откроется — по настройке, даже если он сейчас не работает: тогда на экране папки ошибка с причиной.
    // Спрашивает систему — не в главном потоке
    fun getAccess(): AndroidAppDirectoryAccess = when {
        !directoryPath.isInClosedFolder -> AndroidAppDirectoryAccess.DIRECT
        Settings.CLOSED_FOLDER_ACCESS.valueCompat == ClosedFolderAccess.SHIZUKU -> AndroidAppDirectoryAccess.SHIZUKU
        Settings.CLOSED_FOLDER_ACCESS.valueCompat == ClosedFolderAccess.ROOT -> AndroidAppDirectoryAccess.ROOT
        createIntent().resolveActivity(packageManager) != null -> AndroidAppDirectoryAccess.DOCUMENTS_UI
        else -> AndroidAppDirectoryAccess.NONE
    }

    enum class Type(val relativePath: String, @StringRes val nameRes: Int, val documentUri: Uri) {
        DATA(
            "Android/data", R.string.storage_add_storage_android_data,
            ExternalStorageProviderHacks.DOCUMENT_URI_ANDROID_DATA,
        ),
        OBB(
            "Android/obb", R.string.storage_add_storage_android_obb,
            ExternalStorageProviderHacks.DOCUMENT_URI_ANDROID_OBB,
        ),
    }
}

enum class AndroidAppDirectoryAccess {
    DIRECT, // напрямую: obb с разрешением на установку приложений
    SHIZUKU,
    ROOT,
    DOCUMENTS_UI, // системные «Файлы»
    NONE; // ни root, ни Shizuku, ни системных «Файлов»

    // Папку читает сам mftlrs
    val isInsideApp: Boolean
        get() = this == DIRECT || this == SHIZUKU || this == ROOT
}
