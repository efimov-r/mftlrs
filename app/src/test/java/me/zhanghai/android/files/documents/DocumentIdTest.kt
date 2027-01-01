/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.documents

import java8.nio.file.Path
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.provider.common.getPath
import me.zhanghai.android.files.provider.common.moveToByteString
import me.zhanghai.android.files.provider.sftp.client.Authority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication
import me.zhanghai.android.files.storage.SftpServer
import me.zhanghai.android.files.storage.serverRootPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentIdTest {
    private val memory = linuxPath("/storage/emulated/0")

    private fun pathOf(documentId: String, rootPath: Path = memory): Path? =
        DocumentId.parse(documentId)?.pathIn(rootPath)

    private fun assertKept(path: Path, rootPath: Path = memory) {
        assertEquals(path, pathOf(DocumentId.of(-5, path).toString(), rootPath))
    }

    // Приложения хранят адреса годами — вид не менять
    @Test
    fun format() {
        assertEquals("-5:/storage/emulated/0/DCIM/a.jpg", "${DocumentId.of(-5, memory.resolve("DCIM/a.jpg"))}")
    }

    @Test
    fun path_isKept() {
        assertKept(memory)
        assertKept(memory.resolve("DCIM"))
        assertKept(memory.resolve("Документы/a b:c#d%20?.txt"))
        assertKept(memory.resolve("...")) // обычное имя
        assertKept(linuxPath("/"), linuxPath("/"))
        assertKept(linuxPath("/data"), linuxPath("/"))
    }

    @Test
    fun nameNotInUtf8_isKept() {
        val bytes = "/storage/emulated/0/".toByteArray() + byteArrayOf(0xCF.toByte(), 0xF0.toByte())
        val path = memory.fileSystem.getPath(bytes.moveToByteString())
        assertKept(path)
        assertFalse('\uFFFD' in DocumentId.of(-5, path).toString())
    }

    @Test
    fun server_isNotInId() {
        val server = SftpServer(7, null, Authority("nas", 22, "user"), PasswordAuthentication("1"), "home")
        val root = server.serverRootPath()!!
        val path = root.resolve("home/a.txt")
        assertEquals("7:/home/a.txt", DocumentId.of(7, path).toString())
        assertKept(path, root)
    }

    @Test
    fun outsideOfStorage_isRejected() {
        assertNull(pathOf("1:/storage/emulated/10/a"))
        assertNull(pathOf("1:/data/a"))
        assertNull(pathOf("1:storage/emulated/0/a"))
        assertNull(pathOf("1:"))
    }

    @Test
    fun parentSteps_areRejected() {
        assertNull(pathOf("1:/storage/emulated/0/../10/a"))
        assertNull(pathOf("1:/storage/emulated/0/DCIM/.."))
        assertNull(pathOf("1:/storage/emulated/0/./a"))
        assertNull(pathOf("1:/..", linuxPath("/")))
    }

    @Test
    fun foreignId_isRejected() {
        assertNull(DocumentId.parse(""))
        assertNull(DocumentId.parse("primary:DCIM"))
        assertNull(DocumentId.parse("12"))
        assertNull(DocumentId.parse("1#xyz"))
        assertNull(DocumentId.parse("1#abc"))
        assertNull(pathOf("1:/storage/emulated/0/a\u0000b"))
    }

    @Test
    fun storageId_isParsed() {
        assertEquals(-5L, DocumentId.parse("-5:/a")?.storageId)
        assertEquals(Long.MIN_VALUE, DocumentId.parse("${Long.MIN_VALUE}:/a")?.storageId)
        assertNotNull(DocumentId.parse("1#2f61"))
    }
}
