/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.navigation

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.storage.StorageVolume
import androidx.annotation.DrawableRes
import androidx.annotation.Size
import androidx.annotation.StringRes
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.ui.page.about.AboutPage
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.settings.EditBookmarkDirectoryDialogActivity
import me.zhanghai.android.files.settings.EditBookmarkDirectoryDialogFragment
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsPage
import me.zhanghai.android.files.storage.AddStoragePage
import me.zhanghai.android.files.storage.AndroidAppDirectory
import me.zhanghai.android.files.provider.common.StorageSpace
import me.zhanghai.android.files.storage.AndroidAppDirectoryAccess
import me.zhanghai.android.files.storage.ExternalStorageVolumes
import me.zhanghai.android.files.storage.FileSystemRoot
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.storage.StoragePage
import me.zhanghai.android.files.storage.format
import me.zhanghai.android.files.storage.isStorageSpaceSupported
import me.zhanghai.android.files.storage.localStorageSpace
import me.zhanghai.android.files.storage.readStorageSpace
import me.zhanghai.android.files.storage.mountedExternalStorageVolumes
import me.zhanghai.android.files.storage.serverProtocolName
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.valueCompat

val navigationItems: List<NavigationItem?>
    get() =
        mutableListOf<NavigationItem?>().apply {
            addAll(storageItems)
            add(AddStorageItem())
            val standardDirectoryItems = standardDirectoryItems
            if (standardDirectoryItems.isNotEmpty()) {
                add(null)
                addAll(standardDirectoryItems)
            }
            val bookmarkDirectoryItems = bookmarkDirectoryItems
            if (bookmarkDirectoryItems.isNotEmpty()) {
                add(null)
                addAll(bookmarkDirectoryItems)
            }
            add(null)
            addAll(menuItems)
        }

// Видимые хранилища по порядку списка; «Внешнее хранилище» — подключённые сейчас тома, каждый отдельно
private val storageItems: List<NavigationItem>
    @Size(min = 0)
    get() =
        Settings.STORAGES.valueCompat.filter { it.isVisible }.flatMap { storage ->
            when (storage) {
                is ExternalStorageVolumes ->
                    mountedExternalStorageVolumes.map { StorageVolumeItem(it, storage.id) }
                is AndroidAppDirectory -> listOf(AndroidAppDirectoryItem(storage))
                else -> listOf(PathStorageItem(storage))
            }
        }

private abstract class PathItem(val path: Path) : NavigationItem() {
    override fun isChecked(listener: Listener): Boolean = listener.currentPath == path

    override fun onClick(listener: Listener) {
        if (this is NavigationRoot) {
            listener.navigateToRoot(path)
        } else {
            listener.navigateTo(path)
        }
        listener.closeNavigationDrawer()
    }
}

private class PathStorageItem(
    private val storage: Storage
) : PathItem(storage.path!!), NavigationRoot {
    init {
        require(storage.isVisible)
    }

    override val id: Long
        get() = storage.id

    override val iconRes: Int
        @DrawableRes
        get() = storage.iconRes

    override fun getTitle(context: Context): String = storage.getName(context)

    // Local — free space, except Root (no single space, isStorageSpaceSupported()); server — its
    // protocol (temporarily, the design comes later).
    override fun getSubtitle(context: Context): String? =
        if (storage is FileSystemRoot) {
            null
        } else {
            storage.linuxPath?.let { getStorageSubtitle(it, context) } ?: serverProtocolName(storage)
        }

    override val isEditable: Boolean
        get() = true

    override fun onEdit(listener: Listener) {
        listener.openPage(StoragePage(storage.id))
    }

    override fun getName(context: Context): String = getTitle(context)

    override val hasSpace: Boolean
        get() = isStorageSpaceSupported(storage)

    override fun readSpace(): StorageSpace? = readStorageSpace(storage)
}

// Root, скрытый в панели мест, — всё равно корень крошек и заголовок экрана: любой локальный путь — в Root, в памяти
// или на томе SD и USB (владелец, 2026-12-11)
internal val hiddenFileSystemRoot: NavigationRoot?
    get() = Settings.STORAGES.valueCompat
        .firstOrNull { it is FileSystemRoot && !it.isVisible }
        ?.let { HiddenStorageRoot(it) }

private class HiddenStorageRoot(private val storage: Storage) : NavigationRoot {
    override val path: Path
        get() = storage.path!!

    override val iconRes: Int
        @DrawableRes
        get() = storage.iconRes

    override fun getName(context: Context): String = storage.getName(context)

    override val hasSpace: Boolean
        get() = isStorageSpaceSupported(storage)

    override fun readSpace(): StorageSpace? = readStorageSpace(storage)
}

// Android/data и Android/obb: куда вести, решается при тапе — внутри mftlrs (напрямую, Shizuku, root), в системных
// «Файлах» или никуда
private class AndroidAppDirectoryItem(
    private val storage: AndroidAppDirectory
) : PathItem(storage.directoryPath), NavigationRoot {
    override val id: Long
        get() = storage.id

    override val iconRes: Int
        @DrawableRes
        get() = storage.iconRes

    override fun getTitle(context: Context): String = storage.getName(context)

    override fun onClick(listener: Listener) {
        when (storage.getAccess()) {
            AndroidAppDirectoryAccess.DIRECT, AndroidAppDirectoryAccess.SHIZUKU, AndroidAppDirectoryAccess.ROOT ->
                super.onClick(listener)
            AndroidAppDirectoryAccess.DOCUMENTS_UI -> {
                listener.launchIntent(storage.createIntent())
                listener.closeNavigationDrawer()
            }
            AndroidAppDirectoryAccess.NONE -> application.showToast(R.string.storage_access_none)
        }
    }

    override val isEditable: Boolean
        get() = true

    override fun onEdit(listener: Listener) {
        listener.openPage(StoragePage(storage.id))
    }

    override fun getName(context: Context): String = getTitle(context)

    override val hasSpace: Boolean
        get() = false

    override fun readSpace(): StorageSpace? = null
}

// Подключённый том «Внешнего хранилища»: название и путь — от системы, правка — страница всей записи
private class StorageVolumeItem(
    private val storageVolume: StorageVolume,
    private val storageId: Long
) : PathItem(Paths.get(storageVolume.pathCompat)), NavigationRoot {
    override val id: Long
        get() = storageVolume.hashCode().toLong()

    override val iconRes: Int
        @DrawableRes
        get() = R.drawable.sd_card_icon_white_24dp

    override fun getTitle(context: Context): String = storageVolume.getDescription(context)

    override fun getSubtitle(context: Context): String? =
        getStorageSubtitle(storageVolume.pathCompat, context)

    override val isEditable: Boolean
        get() = true

    override fun onEdit(listener: Listener) {
        listener.openPage(StoragePage(storageId))
    }

    override fun getName(context: Context): String = getTitle(context)

    override val hasSpace: Boolean
        get() = true

    override fun readSpace(): StorageSpace? = localStorageSpace(storageVolume.pathCompat)
}

// The same as on the storage page (storage/StorageSpaces.kt).
private fun getStorageSubtitle(linuxPath: String, context: Context): String? =
    localStorageSpace(linuxPath)?.format(context)

private class AddStorageItem : NavigationItem() {
    override val id: Long = R.string.navigation_add_storage.toLong()

    @DrawableRes
    override val iconRes: Int = R.drawable.add_icon_white_24dp

    override fun getTitle(context: Context): String =
        context.getString(R.string.navigation_add_storage)

    override fun onClick(listener: Listener) {
        listener.openPage(AddStoragePage)
    }
}

private val standardDirectoryItems: List<NavigationItem>
    @Size(min = 0)
    get() =
        StandardDirectoriesLiveData.valueCompat
            .filter { it.isEnabled }
            .map { StandardDirectoryItem(it) }

private class StandardDirectoryItem(
    private val standardDirectory: StandardDirectory
) : PathItem(Paths.get(getExternalStorageDirectory(standardDirectory.relativePath))) {
    init {
        require(standardDirectory.isEnabled)
    }

    override val id: Long
        get() = standardDirectory.id

    override val iconRes: Int
        @DrawableRes
        get() = standardDirectory.iconRes

    override fun getTitle(context: Context): String = standardDirectory.getTitle(context)
}

val standardDirectories: List<StandardDirectory>
    get() {
        val settingsMap = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.associateBy { it.id }
        return DEFAULT_STANDARD_DIRECTORIES.map {
            val settings = settingsMap[it.key]
            if (settings != null) it.withSettings(settings) else it
        }
    }

// @see android.os.Environment#STANDARD_DIRECTORIES. Папки QQ, TIM и WeChat (в Android/data) убраны: на Android 11+ туда
// напрямую не попасть

private val DEFAULT_STANDARD_DIRECTORIES = listOf(
    StandardDirectory(
        R.drawable.alarm_icon_white_24dp, R.string.navigation_standard_directory_alarms,
        Environment.DIRECTORY_ALARMS, false
    ),
    StandardDirectory(
        R.drawable.camera_icon_white_24dp, R.string.navigation_standard_directory_dcim,
        Environment.DIRECTORY_DCIM, true
    ),
    StandardDirectory(
        R.drawable.document_icon_white_24dp, R.string.navigation_standard_directory_documents,
        Environment.DIRECTORY_DOCUMENTS, false),
    StandardDirectory(
        R.drawable.download_icon_white_24dp, R.string.navigation_standard_directory_downloads,
        Environment.DIRECTORY_DOWNLOADS, true
    ),
    StandardDirectory(
        R.drawable.video_icon_white_24dp, R.string.navigation_standard_directory_movies,
        Environment.DIRECTORY_MOVIES, true
    ),
    StandardDirectory(
        R.drawable.audio_icon_white_24dp, R.string.navigation_standard_directory_music,
        Environment.DIRECTORY_MUSIC, true
    ),
    StandardDirectory(
        R.drawable.notification_icon_white_24dp,
        R.string.navigation_standard_directory_notifications, Environment.DIRECTORY_NOTIFICATIONS,
        false
    ),
    StandardDirectory(
        R.drawable.image_icon_white_24dp, R.string.navigation_standard_directory_pictures,
        Environment.DIRECTORY_PICTURES, true
    ),
    StandardDirectory(
        R.drawable.podcast_icon_white_24dp, R.string.navigation_standard_directory_podcasts,
        Environment.DIRECTORY_PODCASTS, false
    ),
    StandardDirectory(
        R.drawable.ringtone_icon_white_24dp, R.string.navigation_standard_directory_ringtones,
        Environment.DIRECTORY_RINGTONES, false
    ),
)

internal fun getExternalStorageDirectory(relativePath: String): String =
    @Suppress("DEPRECATION")
    Environment.getExternalStoragePublicDirectory(relativePath).path

private val bookmarkDirectoryItems: List<NavigationItem>
    @Size(min = 0)
    get() = Settings.BOOKMARK_DIRECTORIES.valueCompat.map { BookmarkDirectoryItem(it) }

private class BookmarkDirectoryItem(
    private val bookmarkDirectory: BookmarkDirectory
) : PathItem(bookmarkDirectory.path) {
    // We cannot simply use super.getId() because different bookmark directories may have
    // the same path.
    override val id: Long
        get() = bookmarkDirectory.id

    @DrawableRes
    override val iconRes: Int = R.drawable.directory_icon_white_24dp

    override fun getTitle(context: Context): String = bookmarkDirectory.name

    override val isEditable: Boolean
        get() = true

    override fun onEdit(listener: Listener) {
        listener.launchIntent(
            EditBookmarkDirectoryDialogActivity::class.createIntent()
                .putArgs(EditBookmarkDirectoryDialogFragment.Args(bookmarkDirectory))
        )
    }
}

private val menuItems: List<NavigationItem>
    @Size(3)
    get() = listOf(
        IntentMenuItem(
            R.drawable.shared_directory_icon_white_24dp, R.string.navigation_ftp_server,
            FtpServerActivity::class.createIntent()
        ),
        PageMenuItem(R.drawable.settings_icon_white_24dp, R.string.navigation_settings, SettingsPage),
        PageMenuItem(R.drawable.about_icon_white_24dp, R.string.navigation_about, AboutPage)
    )

private abstract class MenuItem(
    @DrawableRes override val iconRes: Int,
    @StringRes val titleRes: Int
) : NavigationItem() {
    override fun getTitle(context: Context): String = context.getString(titleRes)
}

private class IntentMenuItem(
    @DrawableRes iconRes: Int,
    @StringRes titleRes: Int,
    private val intent: Intent
) : MenuItem(iconRes, titleRes) {
    override val id: Long
        get() = intent.component.hashCode().toLong()

    override fun onClick(listener: Listener) {
        listener.launchIntent(intent)
        listener.closeNavigationDrawer()
    }
}

// Opens its page next to the list of places: slides in the same bottom sheet, or a dialog over
// the persistent panel.
private class PageMenuItem(
    @DrawableRes iconRes: Int,
    @StringRes titleRes: Int,
    private val page: MftlrsPage
) : MenuItem(iconRes, titleRes) {
    override val id: Long
        get() = titleRes.toLong()

    override fun onClick(listener: Listener) {
        listener.openPage(page)
    }
}
