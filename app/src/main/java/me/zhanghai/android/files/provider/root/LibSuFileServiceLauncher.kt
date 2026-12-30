/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.root

import android.content.ComponentName
import me.zhanghai.android.files.BuildConfig
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.remote.IRemoteFileService
import me.zhanghai.android.files.provider.remote.RemoteFileServiceInterface
import me.zhanghai.android.files.util.createIntent
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val log = Logger("Root")

object LibSuFileServiceLauncher {
    private val lock = Any()

    init {
        // Подробный лог libsu — в logcat (свой, в журнал не перенаправить); в release не нужен
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setInitializers(LibSuShellInitializer::class.java)
                .setFlags(Shell.FLAG_MOUNT_MASTER or Shell.FLAG_REDIRECT_STDERR)
                .setTimeout(TimeUnit.MILLISECONDS.toSeconds(RootFileService.TIMEOUT_MILLIS))
        )
    }

    // Есть ли su — по файлу, не запуская его: запуск мог бы вызвать окно Magisk. Один раз на процесс: su не появится без
    // перезагрузки телефона. Диск — заранее и не в главном потоке (ClosedFolders.initialize)
    val isSuPresent: Boolean by lazy {
        System.getenv("PATH").orEmpty().split(':').any { it.isNotEmpty() && File(it, "su").canExecute() }
    }

    // Окно Magisk, если root ещё не дан; ждёт ответа — не в главном потоке
    internal suspend fun requestRoot(): Boolean =
        try {
            awaitShell()
            true
        } catch (e: RootUnavailableException) {
            log.d(e) { "Root не получен" }
            false
        }

    @Throws(IOException::class)
    internal fun launchService(): IRemoteFileService =
        synchronized(lock) {
            try {
                runBlocking {
                    // Proactively create the shell because RootService doesn't allow us to
                    // handle errors during shell creation.
                    awaitShell()
                    withTimeout(RootFileService.TIMEOUT_MILLIS) { bindService() }
                }
            } catch (e: InterruptedException) {
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: TimeoutCancellationException) {
                throw RootUnavailableException(ClosedFolderProblem.LAUNCH_FAILED, e)
            }
        }

    // Ответа в окне Magisk ждёт не дольше TIMEOUT_MILLIS (setTimeout), дальше — отказ. Полученную оболочку libsu помнит,
    // отказ — нет
    private suspend fun awaitShell() {
        if (!isSuPresent) throw RootUnavailableException(ClosedFolderProblem.ROOT_DENIED)
        suspendCancellableCoroutine<Unit> { continuation ->
            // Shell.getShell(GetShellCallback) doesn't allow handling errors.
            Shell.EXECUTOR.submit {
                try {
                    Shell.getShell()
                    continuation.resume(Unit)
                } catch (e: NoShellException) {
                    continuation.resumeWithException(RootUnavailableException(ClosedFolderProblem.ROOT_DENIED, e))
                }
            }
        }
    }

    private suspend fun bindService(): IRemoteFileService =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                fun fail() {
                    if (continuation.isActive) {
                        continuation.resumeWithException(RootUnavailableException(ClosedFolderProblem.LAUNCH_FAILED))
                    }
                }

                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, service: IBinder) {
                        if (continuation.isActive) continuation.resume(IRemoteFileService.Stub.asInterface(service))
                    }

                    override fun onServiceDisconnected(name: ComponentName) = fail()

                    override fun onBindingDied(name: ComponentName) = fail()

                    override fun onNullBinding(name: ComponentName) = fail()
                }
                RootService.bind(LibSuFileService::class.createIntent(), connection)
                continuation.invokeOnCancellation {
                    // Отмена приходит из любого потока, а RootService — только из главного. Не launch: scope уже отменён
                    application.mainExecutor.execute { RootService.unbind(connection) }
                }
            }
        }

    // Завершает root-процесс и оболочку su. В главном потоке
    internal suspend fun stopService() {
        try {
            RootService.stop(LibSuFileService::class.createIntent())
            withContext(Dispatchers.IO) { Shell.getCachedShell()?.waitAndClose() }
        } catch (e: IOException) {
            log.w(e) { "Оболочка su не закрыта" }
        } catch (e: InterruptedException) {
            log.d(e) { "Оболочка su не закрыта" }
        }
    }
}

private class LibSuShellInitializer : Shell.Initializer() {
    // Prevent normal shells from being created and set as the main shell.
    override fun onInit(context: Context, shell: Shell): Boolean = shell.isRoot
}

class LibSuFileService : RootService() {
    override fun onCreate() {
        super.onCreate()

        RootFileService.main()
    }

    override fun onBind(intent: Intent): IBinder = RemoteFileServiceInterface()
}
