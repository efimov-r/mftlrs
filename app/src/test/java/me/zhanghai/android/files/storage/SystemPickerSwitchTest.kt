/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import me.zhanghai.android.files.provider.sftp.client.Authority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// «Показывать в системном выборе файлов» и «Показывать в панели мест»
class SystemPickerSwitchTest {
    private val added = SftpServer(null, "NAS", Authority("nas", 22, "user"), PasswordAuthentication("1"), "home")

    @Test
    fun addedServer_isShown() {
        assertTrue(added.isVisible)
        assertTrue(added.isInSystemPicker)
    }

    @Test
    fun hidden_isSwitchedOff() {
        val hidden = added.withVisible(false)
        assertFalse(hidden.isVisible)
        assertFalse(hidden.isInSystemPicker)
    }

    @Test
    fun shownAgain_staysSwitchedOff() {
        val shown = added.withVisible(false).withVisible(true)
        assertTrue(shown.isVisible)
        assertFalse(shown.isInSystemPicker)
        assertTrue(shown.withSystemPicker(true).isInSystemPicker)
    }

    @Test
    fun hidden_cannotBeSwitchedOn() {
        assertFalse(added.withVisible(false).withSystemPicker(true).isInSystemPicker)
    }

    @Test
    fun name_changesNothingElse() {
        val renamed = added.withSystemPicker(false).withCustomName("Дом") as SftpServer
        assertEquals("Дом", renamed.customName)
        assertEquals(added.id, renamed.id)
        assertEquals(added.authority, renamed.authority)
        assertEquals(added.relativePath, renamed.relativePath)
        assertTrue(renamed.isVisible)
        assertFalse(renamed.isInSystemPicker)
    }
}
