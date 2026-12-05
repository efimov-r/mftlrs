/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {
    @Test
    fun plainHost_nothingToSplit() {
        assertNull(parseServerAddress("nas.local"))
        assertNull(parseServerAddress("  192.168.1.10 "))
        assertNull(parseServerAddress("fe80::1")) // IPv6 без скобок — не порт
        assertNull(parseServerAddress(""))
    }

    @Test
    fun fullLink() {
        assertEquals(
            ServerAddress("smb", "user", null, "nas", 445, "/Photos/2024"),
            parseServerAddress("smb://user@nas:445/Photos/2024"),
        )
        assertEquals(
            ServerAddress("https", "alice", null, "cloud.example.com", null, "/remote.php/dav/files/alice/"),
            parseServerAddress("HTTPS://alice@cloud.example.com/remote.php/dav/files/alice/?dir=1#top"),
        )
    }

    @Test
    fun passwordAndEncodedParts() {
        assertEquals(
            ServerAddress("ftp", "user name", "p@ss:word", "nas", null, "/Мои фото"),
            parseServerAddress("ftp://user%20name:p%40ss:word@nas/%D0%9C%D0%BE%D0%B8%20%D1%84%D0%BE%D1%82%D0%BE"),
        )
        assertEquals("/a+b%", parseServerAddress("nas/a+b%")?.path) // «+» и неполное %XX не трогаются
    }

    @Test
    fun withoutScheme() {
        assertEquals(ServerAddress(null, "user", null, "nas", null, null), parseServerAddress("user@nas"))
        assertEquals(ServerAddress(null, null, null, "nas", 2121, null), parseServerAddress("nas:2121"))
        assertEquals(ServerAddress(null, null, null, "nas", null, "/Photos"), parseServerAddress("nas/Photos"))
        assertEquals(ServerAddress(null, null, null, "[fe80::1]", 22, null), parseServerAddress("[fe80::1]:22"))
    }

    @Test
    fun windowsPath() {
        assertEquals(
            ServerAddress(null, null, null, "NAS", null, "/Photos/2024"),
            parseServerAddress("""\\NAS\Photos\2024"""),
        )
        assertEquals(ServerAddress(null, null, null, "NAS", null, null), parseServerAddress("""\\NAS"""))
    }

    @Test
    fun invalidPort_staysInHost() {
        assertNull(parseServerAddress("nas:99999"))
        assertNull(parseServerAddress("nas:+21"))
        assertEquals(ServerAddress("ftp", null, null, "nas:abc", null, "/x"), parseServerAddress("ftp://nas:abc/x"))
    }

    @Test
    fun path_normalized() {
        assertEquals("", normalizeServerPath("/"))
        assertEquals("", normalizeServerPath("  "))
        assertEquals("Photos/2024", normalizeServerPath(" /Photos/2024/ "))
        assertEquals("/Photos", serverPathFieldText("Photos"))
        assertEquals("/", serverPathFieldText(""))
    }

    @Test
    fun defaultName_hostAndPath() {
        assertEquals("nas.local", serverDefaultName("nas.local", ""))
        assertEquals("nas.local/Photos", serverDefaultName("nas.local", "Photos"))
    }

    @Test
    fun formDefaultName_fromFieldsOrTypedLink() {
        assertEquals("", serverFormDefaultName(" ", "/Photos"))
        assertEquals("nas/Photos", serverFormDefaultName("nas", "/Photos/"))
        assertEquals("[fe80::1]", serverFormDefaultName("fe80::1", "/"))
        assertEquals("127.0.0.1/Share", serverFormDefaultName("smb://tester@127.0.0.1:4455/Share", "/"))
        assertEquals("nas", serverFormDefaultName("nas:2121", "/")) // порт — не IPv6
        assertEquals("smb:", serverFormDefaultName("smb:", "/")) // ссылка на полуслове — без скобок
    }

    @Test
    fun name_followsUntilEdited() {
        assertEquals("nas2", followServerName("nas", "nas", "nas2")) // не правили
        assertEquals("nas2", followServerName("", "nas", "nas2")) // стёрли
        assertEquals("Фото", followServerName("Фото", "nas", "nas2")) // своё имя
    }
}
