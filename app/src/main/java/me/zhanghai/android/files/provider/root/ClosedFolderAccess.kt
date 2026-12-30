/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.root

// Каким путём открывать закрытые папки — Android/data, Android/obb и всё вне хранилищ (Settings.CLOSED_FOLDER_ACCESS).
// Выбирает только владелец телефона, сам путь не меняется (decisions.md, «Доступ к закрытым папкам»). Хранилища — всегда
// обычным доступом
enum class ClosedFolderAccess {
    ORDINARY,
    SHIZUKU,
    ROOT,
}

// Почему выбранный путь не работает
enum class ClosedFolderProblem {
    SHIZUKU_STOPPED,
    SHIZUKU_NOT_INSTALLED,
    SHIZUKU_DENIED,
    ROOT_DENIED,
    LAUNCH_FAILED, // процесс-помощник не запустился или оборвался
}

// Shizuku на телефоне. STARTING — mftlrs только запущен: Shizuku присылает связь сам, чуть позже
enum class ShizukuStatus {
    NOT_INSTALLED,
    STOPPED,
    STARTING,
    DENIED,
    RUNNING,
}

// Метка на главном экране, окно по нажатию на неё, «Рекомендации». Ни isWorking, ни problem — ещё не известно: Shizuku не
// ответил после запуска mftlrs или root не понадобился (спросить заранее — вызвать окно Magisk)
data class ClosedFolderState(
    val access: ClosedFolderAccess = ClosedFolderAccess.ORDINARY,
    val isWorking: Boolean = false,
    val problem: ClosedFolderProblem? = null,
)

// refusal — запомненный отказ (ClosedFolders); о том, запущен ли Shizuku, верим не ему, а самому Shizuku
internal fun closedFolderState(
    access: ClosedFolderAccess,
    shizuku: ShizukuStatus,
    isRootRunning: Boolean,
    refusal: ClosedFolderProblem?,
): ClosedFolderState = when (access) {
    ClosedFolderAccess.ORDINARY -> ClosedFolderState()
    ClosedFolderAccess.SHIZUKU -> {
        val problem = when (shizuku) {
            ShizukuStatus.NOT_INSTALLED -> ClosedFolderProblem.SHIZUKU_NOT_INSTALLED
            ShizukuStatus.STOPPED -> ClosedFolderProblem.SHIZUKU_STOPPED
            ShizukuStatus.STARTING -> null
            ShizukuStatus.DENIED -> ClosedFolderProblem.SHIZUKU_DENIED
            ShizukuStatus.RUNNING -> refusal
        }
        ClosedFolderState(access, isWorking = shizuku == ShizukuStatus.RUNNING && problem == null, problem)
    }
    ClosedFolderAccess.ROOT -> ClosedFolderState(access, isWorking = isRootRunning && refusal == null, refusal)
}

// Что предложить в настройках: недоступное скрыто, выбранное видно всегда. Shizuku не запущен, но установлен — доступен:
// после перезагрузки телефона он не запущен всегда
internal fun closedFolderAccessOptions(
    selected: ClosedFolderAccess,
    shizuku: ShizukuStatus,
    isSuPresent: Boolean,
): List<ClosedFolderAccess> = ClosedFolderAccess.entries.filter {
    it == selected || when (it) {
        ClosedFolderAccess.ORDINARY -> true
        ClosedFolderAccess.SHIZUKU -> shizuku != ShizukuStatus.NOT_INSTALLED
        ClosedFolderAccess.ROOT -> isSuPresent
    }
}
