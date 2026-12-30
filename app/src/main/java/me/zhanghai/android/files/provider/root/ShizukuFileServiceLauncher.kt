/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.root

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.Keep
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.remote.IRemoteFileService
import me.zhanghai.android.files.provider.remote.RemoteFileServiceInterface
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import java.io.IOException
import java.io.InterruptedIOException

private val log = Logger("Root")

object ShizukuFileServiceLauncher {
    private const val PACKAGE_NAME = "moe.shizuku.privileged.api"

    // В основном репозитории F-Droid Shizuku нет (владелец, 2026-12-31: GitHub)
    private const val RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest"

    // Связь Shizuku присылает сам вскоре после запуска mftlrs; до этого «не запущен» ещё ничего не значит
    private const val START_WAIT_MILLIS = 3000L

    private val lock = Any()
    private val firstStart = CompletableDeferred<Unit>()

    @Volatile
    private var serviceBinder: IBinder? = null // запущенный помощник

    // Запущен ли сервер. Настоящий запрос к нему: остановленный не ответит, даже если об остановке ещё не сообщили
    val isRunning: Boolean
        get() = Shizuku.pingBinder()

    // Sui (модуль Magisk) приложения не имеет, но отвечает как Shizuku
    val status: ShizukuStatus
        get() = when {
            isRunning -> if (isPermissionGranted) ShizukuStatus.RUNNING else ShizukuStatus.DENIED
            !isInstalled -> ShizukuStatus.NOT_INSTALLED
            startWaitMillis > 0 -> ShizukuStatus.STARTING
            else -> ShizukuStatus.STOPPED
        }

    internal val startWaitMillis: Long
        get() = if (firstStart.isCompleted) {
            0
        } else {
            (Process.getStartUptimeMillis() + START_WAIT_MILLIS - SystemClock.uptimeMillis()).coerceAtLeast(0)
        }

    private val isInstalled: Boolean
        get() = try {
            packageManager.getPackageInfo(PACKAGE_NAME, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    // Сервер мог остановиться между проверками — тогда Shizuku бросает RuntimeException
    private val isPermissionGranted: Boolean
        get() = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: RuntimeException) {
            log.d(e) { "Разрешение Shizuku не проверено" }
            false
        }

    private val serviceArgs: Shizuku.UserServiceArgs
        get() = Shizuku.UserServiceArgs(ComponentName(application, ShizukuFileServiceInterface::class.java))
            .debuggable(BuildConfig.DEBUG)
            .daemon(false)
            .processNameSuffix("shizuku")
            .version(BuildConfig.VERSION_CODE)

    // Оба — в главном потоке
    internal fun initialize(onStart: () -> Unit, onStop: () -> Unit) {
        Shizuku.addBinderReceivedListenerSticky {
            firstStart.complete(Unit)
            onStart()
        }
        Shizuku.addBinderDeadListener { onStop() }
    }

    // Не установлен — страница загрузки
    fun createOpenIntent(): Intent = packageManager.getLaunchIntentForPackage(PACKAGE_NAME) ?: createInstallIntent()

    fun createInstallIntent(): Intent = Uri.parse(RELEASES_URL).createViewIntent()

    // Окно Shizuku, ответ ждём сколько угодно. «Больше не спрашивать» — окна не будет: разрешить можно только в самом
    // Shizuku. isRevoked — разрешение отозвали: Shizuku помнит прежнее «да» до перезапуска mftlrs, поэтому спросить, не
    // проверяя
    internal suspend fun requestPermission(isRevoked: Boolean): Boolean =
        try {
            when {
                !isRevoked && isPermissionGranted -> true
                Shizuku.shouldShowRequestPermissionRationale() -> {
                    application.showToast(R.string.closed_folders_shizuku_denied_hint, Toast.LENGTH_LONG)
                    application.startActivitySafe(createOpenIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    false
                }
                else -> awaitPermissionAnswer()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.w(e) { "Разрешение Shizuku не запрошено" }
            false
        }

    private suspend fun awaitPermissionAnswer(): Boolean =
        suspendCancellableCoroutine { continuation ->
            val listener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    if (requestCode != hashCode()) return // ответ на прежний запрос
                    Shizuku.removeRequestPermissionResultListener(this)
                    if (continuation.isActive) continuation.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
            Shizuku.addRequestPermissionResultListener(listener)
            continuation.invokeOnCancellation { Shizuku.removeRequestPermissionResultListener(listener) }
            Shizuku.requestPermission(listener.hashCode())
        }

    // Разрешение здесь не спрашиваем: окно Shizuku посреди чтения папки — неожиданность, а вызов ждал бы ответа без конца
    @Throws(IOException::class)
    internal fun launchService(): IRemoteFileService =
        synchronized(lock) {
            try {
                awaitStart()
                when (status) {
                    ShizukuStatus.NOT_INSTALLED ->
                        throw RootUnavailableException(ClosedFolderProblem.SHIZUKU_NOT_INSTALLED)
                    ShizukuStatus.STOPPED, ShizukuStatus.STARTING ->
                        throw RootUnavailableException(ClosedFolderProblem.SHIZUKU_STOPPED)
                    ShizukuStatus.DENIED -> throw RootUnavailableException(ClosedFolderProblem.SHIZUKU_DENIED)
                    ShizukuStatus.RUNNING -> {}
                }
                runBlocking { withTimeout(RootFileService.TIMEOUT_MILLIS) { bindService() } }
                    .also { serviceBinder = it.asBinder() }
            } catch (e: InterruptedException) {
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: TimeoutCancellationException) {
                throw RootUnavailableException(ClosedFolderProblem.LAUNCH_FAILED, e)
            } catch (e: SecurityException) { // разрешение отозвали, а checkSelfPermission помнит прежнее
                throw RootUnavailableException(ClosedFolderProblem.SHIZUKU_DENIED, e)
            } catch (e: RuntimeException) { // сервер остановился посреди запроса
                val problem = if (isRunning) ClosedFolderProblem.LAUNCH_FAILED else ClosedFolderProblem.SHIZUKU_STOPPED
                throw RootUnavailableException(problem, e)
            }
        }

    private fun awaitStart() {
        if (isRunning || !isInstalled) return
        val waitMillis = startWaitMillis
        if (waitMillis > 0) runBlocking { withTimeoutOrNull(waitMillis) { firstStart.await() } }
    }

    // Shizuku сообщает всем прежним подключениям сразу, поэтому ответ может прийти не один раз — isActive. Остановился
    // раньше, чем помощник запустился, — ответа не будет: слушаем и это
    private suspend fun bindService(): IRemoteFileService {
        var deadListener: Shizuku.OnBinderDeadListener? = null
        try {
            return suspendCancellableCoroutine { continuation ->
                fun fail(problem: ClosedFolderProblem) {
                    if (continuation.isActive) continuation.resumeWithException(RootUnavailableException(problem))
                }

                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, service: IBinder) {
                        if (continuation.isActive) continuation.resume(IRemoteFileService.Stub.asInterface(service))
                    }

                    override fun onServiceDisconnected(name: ComponentName) = fail(ClosedFolderProblem.LAUNCH_FAILED)

                    override fun onBindingDied(name: ComponentName) = fail(ClosedFolderProblem.LAUNCH_FAILED)

                    override fun onNullBinding(name: ComponentName) = fail(ClosedFolderProblem.LAUNCH_FAILED)
                }
                deadListener = Shizuku.OnBinderDeadListener { fail(ClosedFolderProblem.SHIZUKU_STOPPED) }
                    .also { Shizuku.addBinderDeadListener(it) }
                continuation.invokeOnCancellation { stopService() }
                Shizuku.bindUserService(serviceArgs, connection)
            }
        } finally {
            deadListener?.let { Shizuku.removeBinderDeadListener(it) }
        }
    }

    // Завершает процесс-помощник: при смене пути — через Shizuku, а остановился он сам — напрямую. Вслед за Shizuku помощник
    // должен уходить сам, но бывает, что не уходит (2026-12-31, посреди поиска): метка красная, а он работает, и завершить
    // его уже некому до перезагрузки телефона
    internal fun stopService() {
        serviceBinder?.let { destroyService(it) }
        serviceBinder = null
        if (!isRunning) return
        try {
            Shizuku.unbindUserService(serviceArgs, null, true)
        } catch (e: RuntimeException) {
            log.w(e) { "Процесс Shizuku не завершён" }
        }
    }

    // Тот же вызов, каким помощника завершает Shizuku
    private fun destroyService(binder: IBinder) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(IRemoteFileService.DESCRIPTOR)
            binder.transact(ShizukuFileServiceInterface.TRANSACTION_destroy, data, null, IBinder.FLAG_ONEWAY)
        } catch (e: RemoteException) {
            log.d(e) { "Процесс Shizuku уже завершён" }
        } finally {
            data.recycle()
        }
    }
}

@Keep
class ShizukuFileServiceInterface : RemoteFileServiceInterface() {
    init {
        RootFileService.main()
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        // Let super call data.enforceInterface() exactly once.
        if (super.onTransact(code, data, reply, flags)) {
            return true
        }
        return if (code == TRANSACTION_destroy) {
            destroy()
            true
        } else {
            false
        }
    }

    private fun destroy() {
        exitProcess(0)
    }

    companion object {
        @Suppress("ConstPropertyName")
        @SuppressLint("RestrictedApi")
        internal const val TRANSACTION_destroy = ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy
    }
}
