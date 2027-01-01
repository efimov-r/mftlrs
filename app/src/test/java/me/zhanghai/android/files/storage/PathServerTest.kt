/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java8.nio.file.Path
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.sftp.client.Authority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PathServerTest {
    private val nas = Authority("nas", 22, "user")
    private val movedNas = Authority("192.0.2.1", 22, "user")

    private fun server(
        authority: Authority = nas,
        password: String = "1",
        id: Long = 1,
        name: String? = null,
        isVisible: Boolean = true,
    ) = SftpServer(id, name, authority, PasswordAuthentication(password), "home", isVisible)

    private fun Authority.path(path: String): Path = server(this).serverRootPath()!!.resolve(path)

    // Имя сохраняется на каждую букву: ошибка на экране не должна перечитываться, а сервер — получать лишние входы
    @Test
    fun nameAndVisibility_changeNothing() {
        assertEquals(ServerChange.None, serverChange(nas, listOf(server()), listOf(server(name = "NAS"))))
        assertEquals(ServerChange.None, serverChange(nas, listOf(server()), listOf(server(isVisible = false))))
        val notInSystemPicker = server().withSystemPicker(false)
        assertEquals(ServerChange.None, serverChange(nas, listOf(server()), listOf(notInSystemPicker)))
    }

    @Test
    fun password_isLogin() {
        assertEquals(ServerChange.Login, serverChange(nas, listOf(server()), listOf(server(password = "2"))))
    }

    @Test
    fun addedAndRemoved_isLogin() {
        assertEquals(ServerChange.Login, serverChange(nas, emptyList(), listOf(server())))
        assertEquals(ServerChange.Login, serverChange(nas, listOf(server()), emptyList()))
    }

    @Test
    fun address_leadsToSameServer() {
        val moved = server(movedNas)
        assertEquals(ServerChange.Address(moved), serverChange(nas, listOf(server()), listOf(moved)))
    }

    // Второе хранилище того же сервера: прежний адрес по-прежнему открывается
    @Test
    fun address_withAnotherStorageOfSameServer_staysOnOldOne() {
        val another = server(id = 2)
        assertEquals(
            ServerChange.None,
            serverChange(nas, listOf(server(), another), listOf(server(movedNas), another)),
        )
    }

    @Test
    fun otherServers_doNotMatter() {
        val other = server(Authority("other", 22, "user"), id = 2)
        assertEquals(ServerChange.None, serverChange(nas, listOf(server()), listOf(server(), other)))
        assertEquals(ServerChange.None, serverChange(nas, emptyList(), listOf(other)))
    }

    @Test
    fun serverAuthority_ofFolderAndArchive() {
        assertEquals(nas, nas.path("home/docs").serverAuthorityOrNull)
        val archive = nas.path("home/a.zip").createArchiveRootPath()
        assertEquals(nas, archive.resolve("docs").serverAuthorityOrNull)
        assertNull(linuxPath("/storage/emulated/0").serverAuthorityOrNull)
    }

    @Test
    fun onServer_keepsFolder() {
        val moved = server(movedNas)
        assertEquals(movedNas.path("home/docs"), nas.path("home/docs").onServer(nas, moved))
        assertEquals(movedNas.path(""), nas.path("").onServer(nas, moved))
        // Папка другого сервера и память телефона в той же цепочке — как есть
        val other = Authority("other", 22, "user").path("home")
        assertEquals(other, other.onServer(nas, moved))
        assertEquals(linuxPath("/sdcard"), linuxPath("/sdcard").onServer(nas, moved))
    }

    @Test
    fun onServer_keepsFolderInArchive() {
        val inArchive = nas.path("home/a.zip").createArchiveRootPath().resolve("docs/old")
        val expected = movedNas.path("home/a.zip").createArchiveRootPath().resolve("docs/old")
        assertEquals(expected, inArchive.onServer(nas, server(movedNas)))
    }
}
