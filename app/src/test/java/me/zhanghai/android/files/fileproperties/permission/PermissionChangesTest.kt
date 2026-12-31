/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.permission

import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.util.Success
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PermissionChangesTest {
    private fun changes(
        place: PermissionPlace,
        access: ClosedFolderAccess = ClosedFolderAccess.ORDINARY,
        isSymbolicLink: Boolean = false,
    ): PermissionChanges = permissionChanges(place, access, isSymbolicLink)

    private val nothing = PermissionChanges(
        PrincipalChoice.NONE, isModeChangeable = false, isSeLinuxContextChangeable = false
    )
    private val modeOnly = nothing.copy(isModeChangeable = true)

    @Test
    fun sharedMemoryAndArchive_nothingEvenWithRoot() {
        for (access in ClosedFolderAccess.entries) {
            assertEquals(nothing, changes(PermissionPlace.SHARED_MEMORY, access))
            assertEquals(nothing, changes(PermissionPlace.ARCHIVE, access))
        }
    }

    @Test
    fun ownFolder_modeOnlyEvenWithRoot() {
        for (access in ClosedFolderAccess.entries) assertEquals(modeOnly, changes(PermissionPlace.OWN_FOLDER, access))
    }

    @Test
    fun closedFolder_ownerAndSeLinuxOnlyWithRoot() {
        val place = PermissionPlace.CLOSED_FOLDER
        val everything = PermissionChanges(
            PrincipalChoice.LIST, isModeChangeable = true, isSeLinuxContextChangeable = true
        )
        assertEquals(everything, changes(place, ClosedFolderAccess.ROOT))
        assertEquals(modeOnly, changes(place, ClosedFolderAccess.SHIZUKU))
        assertEquals(modeOnly, changes(place, ClosedFolderAccess.ORDINARY))
    }

    @Test
    fun server_ownerByNumberWithAnyAccess() {
        for (access in ClosedFolderAccess.entries) {
            assertEquals(
                modeOnly.copy(principal = PrincipalChoice.NUMBER), changes(PermissionPlace.SERVER, access)
            )
        }
    }

    @Test
    fun symbolicLink_nothingAnywhere() {
        for (place in PermissionPlace.entries) {
            for (access in ClosedFolderAccess.entries) {
                assertEquals(nothing, changes(place, access, isSymbolicLink = true))
            }
        }
    }

    @Test
    fun parsePrincipalId_onlyNumbersInRange() {
        assertEquals(0, parsePrincipalId("0"))
        assertEquals(1000, parsePrincipalId(" 1000 "))
        assertEquals(Int.MAX_VALUE, parsePrincipalId("2147483647"))
        for (text in listOf("", " ", "-1", "2147483648", "4294967295", "1.5", "root")) {
            assertNull(text, parsePrincipalId(text))
        }
    }

    @Test
    fun filtered_ignoresCase() {
        val telegram = PrincipalItem(10234, "u0_a234", emptyList(), listOf("Telegram"))
        val shell = PrincipalItem(2000, "shell", emptyList(), emptyList())
        val principals = Success(listOf(shell, telegram))
        assertEquals(listOf(telegram), principals.filtered("telegram").value)
        assertEquals(listOf(shell), principals.filtered("SHELL").value)
        assertEquals(listOf(telegram), principals.filtered("234").value)
        assertEquals(emptyList<PrincipalItem>(), principals.filtered("signal").value)
    }
}
