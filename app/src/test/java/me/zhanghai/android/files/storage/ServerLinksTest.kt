/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerLinksTest {
    private fun candidate(
        id: Long,
        host: String = "nas",
        username: String = "alice",
        domain: String? = null,
        type: ServerLinkType = ServerLinkType.SMB,
        scheme: String = "smb",
        port: Int = 445,
    ) = ServerLinkCandidate(id, type, scheme, host, port, username, domain)

    @Test
    fun parse_defaultPortsAndPath() {
        val smb = parseServerLink("smb://alice@nas/Photos/2024/")!!
        assertEquals(ServerLinkType.SMB, smb.type)
        assertEquals(445, smb.port)
        assertEquals("alice", smb.username)
        assertEquals("Photos/2024", smb.relativePath)

        assertEquals(22, parseServerLink("sftp://nas")!!.port)
        assertEquals(990, parseServerLink("ftps://nas")!!.port)
        assertEquals(21, parseServerLink("ftpes://nas")!!.port)
        assertEquals(2121, parseServerLink("ftp://nas:2121/pub")!!.port)
        assertEquals("", parseServerLink("ftp://nas/")!!.relativePath)
    }

    @Test
    fun parse_webDavSchemes() {
        val webdav = parseServerLink("webdav://cloud/dav")!!
        assertEquals(ServerLinkType.WEBDAV, webdav.type)
        assertEquals("dav", webdav.scheme)
        assertEquals(80, webdav.port)
        val webdavs = parseServerLink("webdavs://cloud")!!
        assertEquals("davs", webdavs.scheme)
        assertEquals(443, webdavs.port)
        assertEquals("davs", parseServerLink("DAVS://cloud")!!.scheme)
    }

    @Test
    fun parse_smbDomainAndIpv6() {
        val link = parseServerLink("smb://WORK;bob@[fe80::1]:4455/share")!!
        assertEquals("WORK", link.domain)
        assertEquals("bob", link.username)
        assertEquals("[fe80::1]", link.host)
        assertEquals(4455, link.port)
    }

    @Test
    fun parse_notServerLink() {
        assertNull(parseServerLink("https://example.com/a"))
        assertNull(parseServerLink("file:///sdcard"))
        assertNull(parseServerLink("smb://"))
        assertNull(parseServerLink("nas/share"))
    }

    @Test
    fun find_sameAuthority() {
        val link = parseServerLink("smb://alice@NAS/Photos")!!
        val candidates = listOf(candidate(1, username = "bob"), candidate(2))

        assertEquals(2L, findServerLinkCandidate(link, candidates)?.id)
    }

    @Test
    fun find_withoutUser_onlyServerOnAddress() {
        val link = parseServerLink("smb://nas/Photos")!!

        assertEquals(1L, findServerLinkCandidate(link, listOf(candidate(1), candidate(2, host = "pc")))?.id)
        // Двое пользователей на одном адресе — не угадать, форма
        assertNull(findServerLinkCandidate(link, listOf(candidate(1), candidate(2, username = "bob"))))
        // Два хранилища одной учётной записи (разные папки) — одна запись
        assertEquals(1L, findServerLinkCandidate(link, listOf(candidate(1), candidate(2)))?.id)
    }

    @Test
    fun find_otherPortSchemeOrDomain_none() {
        val candidates = listOf(candidate(1, domain = "HOME"))

        assertNull(findServerLinkCandidate(parseServerLink("smb://alice@nas:4455")!!, candidates))
        assertNull(findServerLinkCandidate(parseServerLink("smb://WORK;alice@nas")!!, candidates))
        assertEquals(1L, findServerLinkCandidate(parseServerLink("smb://home;alice@nas")!!, candidates)?.id)

        val ftps = candidate(2, type = ServerLinkType.FTP, scheme = "ftps", port = 990)
        assertNull(findServerLinkCandidate(parseServerLink("ftp://alice@nas:990")!!, listOf(ftps)))
        assertEquals(2L, findServerLinkCandidate(parseServerLink("ftps://alice@nas")!!, listOf(ftps))?.id)
    }
}
