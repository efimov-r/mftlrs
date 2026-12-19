/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.root

import android.annotation.SuppressLint
import android.content.Context
import android.os.Process
import android.os.SystemClock
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.compat.UserHandleCompat
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.FileSystemProviders
import me.zhanghai.android.files.provider.remote.IRemoteFileService
import me.zhanghai.android.files.provider.remote.RemoteFileService
import me.zhanghai.android.files.provider.remote.RemoteFileSystemException
import me.zhanghai.android.files.provider.remote.RemoteInterface
import me.zhanghai.android.files.util.lazyReflectedMethod

// В процессе приложения — журнал; в самом root-процессе журнал не запущен — только logcat
private val log = Logger("Root")

// We are expanding our root file service to shell UID, but let's keep the original name since it's
// a bit awkward to express root-or-shell-UID in one or two words.
val isRunningAsRoot =
    when (UserHandleCompat.getAppId(Process.myUid())) {
        Process.ROOT_UID, Process.SHELL_UID -> true
        else -> false
    }

@SuppressLint("StaticFieldLeak")
lateinit var rootContext: Context private set

object RootFileService : RemoteFileService(RemoteInterface { launchRootService() }) {
    const val TIMEOUT_MILLIS = 15 * 1000L

    // Not actually restricted because there's no restriction when running as root.
    //@RestrictedHiddenApi
    private val activityThreadCurrentActivityThreadMethod by lazyReflectedMethod(
        "android.app.ActivityThread", "currentActivityThread"
    )
    //@RestrictedHiddenApi
    private val activityThreadGetSystemContextMethod by lazyReflectedMethod(
        "android.app.ActivityThread", "getSystemContext"
    )

    fun main() {
        log.i { "Root-процесс: контекст пакета" }
        rootContext = createPackageContext(BuildConfig.APPLICATION_ID)
        log.i { "Root-процесс: файловые системы" }
        FileSystemProviders.install()
        FileSystemProviders.overflowWatchEvents = true
    }

    private fun createPackageContext(packageName: String): Context {
        val activityThread = activityThreadCurrentActivityThreadMethod.invoke(null)
        val systemContext = activityThreadGetSystemContextMethod.invoke(activityThread) as Context
        return systemContext.createPackageContext(
            packageName, Context.CONTEXT_IGNORE_SECURITY or Context.CONTEXT_INCLUDE_CODE
        )
    }
}

// Shizuku, если запущен, иначе su. Запустился — I (раз на процесс приложения); нет — W с причиной, без стека: при
// «Root-доступ: Автоматически» без root это повторяется на каждом пути вне хранилищ
@Throws(RemoteFileSystemException::class)
private fun launchRootService(): IRemoteFileService {
    val isShizuku = ShizukuFileServiceLauncher.isAvailable()
    val way = if (isShizuku) "Shizuku" else "su"
    val startMillis = SystemClock.uptimeMillis()
    return try {
        val service = if (isShizuku) {
            ShizukuFileServiceLauncher.launchService()
        } else {
            LibSuFileServiceLauncher.launchService()
        }
        log.i { "Root-процесс запущен через $way за ${SystemClock.uptimeMillis() - startMillis} мс" }
        service
    } catch (e: RemoteFileSystemException) {
        log.w { "Root-процесс не запущен через $way: ${e.message}" }
        throw RootUnavailableException(e)
    }
}
