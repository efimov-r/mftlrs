/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.root

import org.junit.Assert.assertEquals
import org.junit.Test

class ClosedFolderAccessTest {
    private fun shizukuState(shizuku: ShizukuStatus, refusal: ClosedFolderProblem? = null): ClosedFolderState =
        closedFolderState(ClosedFolderAccess.SHIZUKU, shizuku, isRootRunning = false, refusal)

    private fun rootState(isRootRunning: Boolean, refusal: ClosedFolderProblem? = null): ClosedFolderState =
        closedFolderState(ClosedFolderAccess.ROOT, ShizukuStatus.NOT_INSTALLED, isRootRunning, refusal)

    private fun problem(access: ClosedFolderAccess, problem: ClosedFolderProblem) =
        ClosedFolderState(access, isWorking = false, problem)

    @Test
    fun ordinary_hasNoProblems() {
        val state = closedFolderState(
            ClosedFolderAccess.ORDINARY, ShizukuStatus.STOPPED, isRootRunning = false, ClosedFolderProblem.ROOT_DENIED
        )
        assertEquals(ClosedFolderState(), state)
    }

    @Test
    fun shizuku_followsItsStatus() {
        val access = ClosedFolderAccess.SHIZUKU
        assertEquals(ClosedFolderState(access, isWorking = true), shizukuState(ShizukuStatus.RUNNING))
        // Ещё не ответил — ни «работает», ни «остановился»
        assertEquals(ClosedFolderState(access), shizukuState(ShizukuStatus.STARTING))
        assertEquals(problem(access, ClosedFolderProblem.SHIZUKU_STOPPED), shizukuState(ShizukuStatus.STOPPED))
        assertEquals(problem(access, ClosedFolderProblem.SHIZUKU_DENIED), shizukuState(ShizukuStatus.DENIED))
        assertEquals(
            problem(access, ClosedFolderProblem.SHIZUKU_NOT_INSTALLED), shizukuState(ShizukuStatus.NOT_INSTALLED)
        )
    }

    @Test
    fun shizuku_rememberedRefusal() {
        val refusal = ClosedFolderProblem.LAUNCH_FAILED
        assertEquals(problem(ClosedFolderAccess.SHIZUKU, refusal), shizukuState(ShizukuStatus.RUNNING, refusal))
        // Остановлен — важнее прежнего отказа
        assertEquals(
            problem(ClosedFolderAccess.SHIZUKU, ClosedFolderProblem.SHIZUKU_STOPPED),
            shizukuState(ShizukuStatus.STOPPED, refusal),
        )
    }

    @Test
    fun root_unknownUntilNeeded() {
        val access = ClosedFolderAccess.ROOT
        assertEquals(ClosedFolderState(access), rootState(isRootRunning = false))
        assertEquals(ClosedFolderState(access, isWorking = true), rootState(isRootRunning = true))
        assertEquals(
            problem(access, ClosedFolderProblem.ROOT_DENIED),
            rootState(isRootRunning = false, ClosedFolderProblem.ROOT_DENIED),
        )
    }

    @Test
    fun options_onlyAvailable() {
        val ordinary = ClosedFolderAccess.ORDINARY
        val shizuku = ClosedFolderAccess.SHIZUKU
        val root = ClosedFolderAccess.ROOT
        assertEquals(
            listOf(ordinary), closedFolderAccessOptions(ordinary, ShizukuStatus.NOT_INSTALLED, isSuPresent = false)
        )
        // Не запущен, но установлен
        assertEquals(
            listOf(ordinary, shizuku), closedFolderAccessOptions(ordinary, ShizukuStatus.STOPPED, isSuPresent = false)
        )
        assertEquals(
            listOf(ordinary, root), closedFolderAccessOptions(ordinary, ShizukuStatus.NOT_INSTALLED, isSuPresent = true)
        )
        assertEquals(
            listOf(ordinary, shizuku, root),
            closedFolderAccessOptions(ordinary, ShizukuStatus.RUNNING, isSuPresent = true),
        )
    }

    // Shizuku удалили, root убрали — выбранное видно, чтобы его можно было сменить
    @Test
    fun options_selectedIsAlwaysThere() {
        assertEquals(
            listOf(ClosedFolderAccess.ORDINARY, ClosedFolderAccess.SHIZUKU),
            closedFolderAccessOptions(ClosedFolderAccess.SHIZUKU, ShizukuStatus.NOT_INSTALLED, isSuPresent = false),
        )
        assertEquals(
            listOf(ClosedFolderAccess.ORDINARY, ClosedFolderAccess.ROOT),
            closedFolderAccessOptions(ClosedFolderAccess.ROOT, ShizukuStatus.NOT_INSTALLED, isSuPresent = false),
        )
    }
}
