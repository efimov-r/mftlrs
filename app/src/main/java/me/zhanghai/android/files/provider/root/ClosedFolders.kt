/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.root

import android.os.IBinder
import android.os.RemoteException
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.remote.IRemoteFileService
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.valueCompat
import java.io.IOException

private val log = Logger("Root")

// Доступ к закрытым папкам: работает ли выбранный путь, смена пути, запуск и остановка процесса-помощника. Один на
// процесс mftlrs, в самом помощнике не используется. Настройка общая для всех окон (владелец, 2026-12-31)
object ClosedFolders {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ClosedFolderState())
    val state: StateFlow<ClosedFolderState> = _state.asStateFlow()

    // Путь сменили или он снова заработал: слежение за папкой, начатое через прежний процесс, умерло вместе с ним
    internal val pathChanges: Flow<Unit> = state
        .map { it.access to (it.problem == null) }
        .distinctUntilChanged()
        .map {}

    private val stateUpdates = Channel<Unit>(Channel.CONFLATED)

    // Отказ помним: иначе каждый файл снова ждал бы запуска, а при root вызывал окно Magisk. Забывает его просьба
    // пользователя (forgetRefusal, requestAccess), смена пути и новый запуск Shizuku
    @Volatile
    private var refusal: ClosedFolderProblem? = null

    @Volatile
    private var rootBinder: IBinder? = null

    private var access: ClosedFolderAccess? = null // null — до первого значения настройки
    private var requestJob: Job? = null

    fun initialize() {
        ShizukuFileServiceLauncher.initialize(onStart = {
            log.i { "Shizuku на связи" }
            refusal = null
            updateState()
        }, onStop = {
            log.i { "Shizuku остановился" }
            ShizukuFileServiceLauncher.stopService()
            updateState()
        })
        scope.launch(Dispatchers.IO) {
            log.d { "su ${if (LibSuFileServiceLauncher.isSuPresent) "есть" else "нет"}" } // настройки спросят уже готовое
            for (update in stateUpdates) {
                val state = readState()
                if (state != _state.value) log.d { "Закрытые папки: $state" }
                _state.value = state
            }
        }
        Settings.CLOSED_FOLDER_ACCESS.observeForever { onAccessChanged(it) }
    }

    // Shizuku могли удалить, пока mftlrs был не на экране
    fun updateState() {
        stateUpdates.trySend(Unit)
    }

    private fun readState(): ClosedFolderState {
        val access = Settings.CLOSED_FOLDER_ACCESS.valueCompat
        val shizuku = if (access == ClosedFolderAccess.SHIZUKU) {
            ShizukuFileServiceLauncher.status
        } else {
            ShizukuStatus.NOT_INSTALLED
        }
        if (shizuku == ShizukuStatus.STARTING) {
            scope.launch {
                delay(ShizukuFileServiceLauncher.startWaitMillis)
                updateState()
            }
        }
        return closedFolderState(access, shizuku, rootBinder?.isBinderAlive == true, refusal)
    }

    private fun onAccessChanged(newAccess: ClosedFolderAccess) {
        val oldAccess = access
        access = newAccess
        if (oldAccess == newAccess) return
        if (oldAccess != null) log.i { "Закрытые папки: $oldAccess → $newAccess" }
        refusal = null
        updateState()
        when (oldAccess) {
            ClosedFolderAccess.SHIZUKU -> scope.launch(Dispatchers.IO) { ShizukuFileServiceLauncher.stopService() }
            ClosedFolderAccess.ROOT -> scope.launch { LibSuFileServiceLauncher.stopService() }
            ClosedFolderAccess.ORDINARY, null -> {}
        }
    }

    // «Разрешить» и «Попробовать снова»: тот же путь, спросить ещё раз
    fun requestAccess() {
        changeAccess(Settings.CLOSED_FOLDER_ACCESS.valueCompat)
    }

    // Выбор в настройках и «Обычный доступ» в окне метки. Разрешение Shizuku или root спрашивает сразу, отказали —
    // остаётся прежний путь. Shizuku не запущен — спросить не у кого: путь меняется, метка покажет, что он не работает
    fun changeAccess(access: ClosedFolderAccess) {
        requestJob?.cancel()
        requestJob = scope.launch {
            val isGranted = when (access) {
                ClosedFolderAccess.ORDINARY -> true
                ClosedFolderAccess.SHIZUKU -> !ShizukuFileServiceLauncher.isRunning ||
                    ShizukuFileServiceLauncher.requestPermission(isRevoked = refusal == ClosedFolderProblem.SHIZUKU_DENIED)
                ClosedFolderAccess.ROOT -> withContext(Dispatchers.IO) { LibSuFileServiceLauncher.requestRoot() }
                    .also { if (!it) application.showToast(R.string.file_error_no_root) }
            }
            log.i { "Запрос доступа $access: ${if (isGranted) "получен" else "отказ"}" }
            if (!isGranted) return@launch
            refusal = null
            Settings.CLOSED_FOLDER_ACCESS.putValue(access)
            updateState()
        }
    }

    // «Повторить», «Обновить» в закрытой папке: следующее обращение снова попробует запустить процесс
    fun forgetRefusal() {
        if (refusal == null) return
        log.d { "Прежний отказ забыт: $refusal" }
        refusal = null
        updateState()
    }

    // Процесс-помощник по выбранному пути; ждёт запуска — не в главном потоке. Вызывает RootFileService, по одному разу
    // на процесс
    @Throws(IOException::class)
    internal fun launchService(): IRemoteFileService {
        refusal?.let { throw RootUnavailableException(it) }
        val access = Settings.CLOSED_FOLDER_ACCESS.valueCompat
        val startMillis = SystemClock.uptimeMillis()
        val service = try {
            when (access) {
                ClosedFolderAccess.SHIZUKU -> ShizukuFileServiceLauncher.launchService()
                ClosedFolderAccess.ROOT -> LibSuFileServiceLauncher.launchService()
                // Путь сменили, пока вызов сюда шёл
                ClosedFolderAccess.ORDINARY -> throw RootUnavailableException(ClosedFolderProblem.LAUNCH_FAILED)
            }
        } catch (e: RootUnavailableException) {
            onLaunchFailed(access, e)
            throw e
        }
        log.i { "Процесс для закрытых папок запущен ($access) за ${SystemClock.uptimeMillis() - startMillis} мс" }
        val binder = service.asBinder()
        if (access == ClosedFolderAccess.ROOT) rootBinder = binder
        try {
            binder.linkToDeath({ onServiceDied(access) }, 0)
        } catch (e: RemoteException) {
            throw serviceDiedException(e)
        }
        updateState()
        return service
    }

    // Журнал — один раз на отказ: пока Shizuku не запущен, сюда приходит каждый файл
    private fun onLaunchFailed(access: ClosedFolderAccess, e: RootUnavailableException) {
        val message = { "Процесс для закрытых папок не запущен ($access): ${e.message}" }
        if (_state.value.problem != e.problem) log.w(message = message) else log.d(message = message)
        // Запущен ли Shizuku, сообщает он сам — помнить нечего
        val isRemembered = when (e.problem) {
            ClosedFolderProblem.SHIZUKU_STOPPED, ClosedFolderProblem.SHIZUKU_NOT_INSTALLED -> false
            ClosedFolderProblem.SHIZUKU_DENIED, ClosedFolderProblem.ROOT_DENIED, ClosedFolderProblem.LAUNCH_FAILED -> true
        }
        if (isRemembered && access == Settings.CLOSED_FOLDER_ACCESS.valueCompat) refusal = e.problem
        updateState()
    }

    private fun onServiceDied(access: ClosedFolderAccess) {
        log.i { "Процесс для закрытых папок завершился ($access)" }
        updateState()
    }

    // Процесс умер посреди вызова. Shizuku останавливается раньше своего помощника, поэтому причина уже известна; отказ не
    // помним: «Повторить» запустит процесс заново
    internal fun serviceDiedException(cause: Throwable?): RootUnavailableException {
        val problem = if (Settings.CLOSED_FOLDER_ACCESS.valueCompat == ClosedFolderAccess.SHIZUKU) {
            when (ShizukuFileServiceLauncher.status) {
                ShizukuStatus.NOT_INSTALLED -> ClosedFolderProblem.SHIZUKU_NOT_INSTALLED
                ShizukuStatus.STOPPED, ShizukuStatus.STARTING -> ClosedFolderProblem.SHIZUKU_STOPPED
                ShizukuStatus.DENIED -> ClosedFolderProblem.SHIZUKU_DENIED
                ShizukuStatus.RUNNING -> ClosedFolderProblem.LAUNCH_FAILED
            }
        } else {
            ClosedFolderProblem.LAUNCH_FAILED
        }
        return RootUnavailableException(problem, cause)
    }
}
