/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.linux

import android.app.AppOpsManager
import android.os.Parcel
import android.os.Parcelable
import android.os.Process
import java.io.File
import java.io.IOException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException
import java8.nio.file.WatchEvent
import java8.nio.file.WatchKey
import java8.nio.file.WatchService
import kotlin.concurrent.Volatile
import me.zhanghai.android.files.app.appOpsManager
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.AppOpsManagerCompat
import me.zhanghai.android.files.compat.checkOpRawNoThrowCompat
import me.zhanghai.android.files.compat.pathFileCompat
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.ByteStringListPath
import me.zhanghai.android.files.provider.root.RootablePath
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.util.readParcelable
import me.zhanghai.android.files.util.valueCompat

internal class LinuxPath : ByteStringListPath<LinuxPath>, RootablePath {
    private val fileSystem: LinuxFileSystem

    constructor(fileSystem: LinuxFileSystem, path: ByteString) : super(
        LinuxFileSystem.SEPARATOR, path
    ) {
        this.fileSystem = fileSystem
    }

    private constructor(
        fileSystem: LinuxFileSystem,
        absolute: Boolean,
        segments: List<ByteString>
    ) : super(LinuxFileSystem.SEPARATOR, absolute, segments) {
        this.fileSystem = fileSystem
    }

    override fun isPathAbsolute(path: ByteString): Boolean =
        path.isNotEmpty() && path[0] == LinuxFileSystem.SEPARATOR

    override fun createPath(path: ByteString): LinuxPath = LinuxPath(fileSystem, path)

    override fun createPath(absolute: Boolean, segments: List<ByteString>): LinuxPath =
        LinuxPath(fileSystem, absolute, segments)

    override val defaultDirectory: LinuxPath
        get() = fileSystem.defaultDirectory

    override fun getFileSystem(): LinuxFileSystem = fileSystem

    override fun getRoot(): LinuxPath? = if (isAbsolute) fileSystem.rootDirectory else null

    @Throws(IOException::class)
    override fun toRealPath(vararg options: LinkOption): LinuxPath {
        throw UnsupportedOperationException()
    }

    override fun toFile(): File = File(toString())

    @Throws(IOException::class)
    override fun register(
        watcher: WatchService,
        events: Array<WatchEvent.Kind<*>>,
        vararg modifiers: WatchEvent.Modifier
    ): WatchKey {
        if (watcher !is LocalLinuxWatchService) {
            throw ProviderMismatchException(watcher.toString())
        }
        return watcher.register(this, events, *modifiers)
    }

    override fun isRootRequired(isAttributeAccess: Boolean): Boolean {
        val file = toFile()
        if (appDirectories.any { file.startsWith(it) }) return false
        val isAccessible = StorageVolumeListLiveData.valueCompat.any {
            val storageVolumeDirectory = it.pathFileCompat
            file.startsWith(storageVolumeDirectory) &&
                file.isAccessibleInStorageVolume(storageVolumeDirectory, isAttributeAccess)
        }
        // Карта или флешка вынута: Shizuku и root её тоже не прочитают, а ответ «нет такой папки» без них — сразу
        return !isAccessible && !isOnMissingVolume
    }

    private fun File.isAccessibleInStorageVolume(
        storageVolumeDirectory: File,
        isAttributeAccess: Boolean
    ): Boolean {
        val parentDirectory = parentFile
        val androidDataDirectory = storageVolumeDirectory.resolve(FILE_ANDROID_DATA)
        val isInAndroidDataDirectory = if (isAttributeAccess && parentDirectory != null) {
            parentDirectory.startsWith(androidDataDirectory)
        } else {
            startsWith(androidDataDirectory)
        }
        val appPackageName = application.packageName
        if (isInAndroidDataDirectory) {
            val appDataDirectory = androidDataDirectory.resolve(appPackageName)
            return startsWith(appDataDirectory)
        }
        val androidObbDirectory = storageVolumeDirectory.resolve(FILE_ANDROID_OBB)
        val isInAndroidObbDirectory = if (isAttributeAccess && parentDirectory != null) {
            parentDirectory.startsWith(androidObbDirectory)
        } else {
            startsWith(androidObbDirectory)
        }
        if (isInAndroidObbDirectory) {
            // Note that StorageManagerService won't automatically kill and restart our process
            // when we are granted REQUEST_INSTALL_PACKAGES for us to get access to Android/obb
            // immediately since S, similar to it not automatically killing and restarting our
            // process when we are granted MANAGE_EXTERNAL_STORAGE for us to get access to
            // external storage volumes immediately. But we aren't handling the latter anyway,
            // so let's not handle the former here either.
            if (isRequestInstallPackagesAllowed()) {
                return true
            }
            val appObbDirectory = androidObbDirectory.resolve(appPackageName)
            return startsWith(appObbDirectory)
        }
        return true
    }

    private constructor(source: Parcel) : super(source) {
        fileSystem = source.readParcelable()!!
    }

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)

        dest.writeParcelable(fileSystem, flags)
    }

    companion object {
        @JvmField
        val CREATOR = object : Parcelable.Creator<LinuxPath> {
            override fun createFromParcel(source: Parcel): LinuxPath = LinuxPath(source)

            override fun newArray(size: Int): Array<LinuxPath?> = arrayOfNulls(size)
        }

        // Своя папка mftlrs, по обоим её путям, и та, что доступна до разблокировки телефона: открыта и без Shizuku и root
        private val appDirectories by lazy {
            val info = application.applicationInfo // не Context.dataDir: он обращается к диску, а спрашивает и главный поток
            listOf(File(info.dataDir), File("/data/data", info.packageName), File(info.deviceProtectedDataDir))
        }

        private val FILE_ANDROID_DATA = File("Android/data")
        private val FILE_ANDROID_OBB = File("Android/obb")

        // IPC for checking the app op is expensive, and we'll be killed by StorageManagerService
        // when losing the app op, so let's just cache the result if it was ever allowed.
        @Volatile
        private var wasRequestInstallPackagesAllowed = false
        private fun isRequestInstallPackagesAllowed(): Boolean {
            if (wasRequestInstallPackagesAllowed) {
                return true
            }
            // We'll never have the signature|appop permission itself, so we only need to check the
            // app op against MODE_ALLOWED.
            return (
                appOpsManager.checkOpRawNoThrowCompat(
                    AppOpsManagerCompat.OPSTR_REQUEST_INSTALL_PACKAGES,
                    Process.myUid(),
                    application.opPackageName,
                    null
                ) == AppOpsManager.MODE_ALLOWED
            )
                .also { wasRequestInstallPackagesAllowed = it }
        }
    }
}

val Path.isLinuxPath: Boolean
    get() = this is LinuxPath
