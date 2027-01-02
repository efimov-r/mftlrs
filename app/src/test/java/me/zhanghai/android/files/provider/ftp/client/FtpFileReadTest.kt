/*
 * Copyright (c) 2027 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import me.zhanghai.android.files.file.FileError
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.provider.ftp.checkFtpReadSize
import me.zhanghai.android.files.provider.ftp.createFtpRootPath
import org.apache.commons.net.ftp.FTPClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import kotlin.random.Random

// Чтение файла с крошечного FTP-сервера, который может оборвать передачу
class FtpFileReadTest {
    private val content = Random(1).nextBytes(600 * 1024)

    private val server = FtpServer(content)
    private val client = PlainFtpClient()
    private var releaseCount = 0

    @After
    fun disconnect() {
        client.disconnect()
        server.close()
    }

    @Test
    fun wholeFile() {
        val stream = openStream()

        assertArrayEquals(content, stream.readBytes())
        assertEquals(-1, stream.read())
        assertEquals(0, stream.available())
        stream.close()
        stream.close()

        assertEquals(1, releaseCount)
        assertTrue(client.sendNoOp()) // ответ прочитан ровно один раз: соединение годится дальше
    }

    @Test
    fun emptyFile() {
        server.transfer = { Transfer(size = 0) }

        assertEquals(0, openStream().use { it.readBytes() }.size)
        assertTrue(client.sendNoOp())
    }

    // Ошибка — из чтения, а не из close(): копия тогда ещё не считается готовой
    @Test
    fun connectionLost_isReadError() {
        server.transfer = { Transfer(size = 1000, reply = "426 Connection closed; transfer aborted.") }
        val stream = openStream()
        val received = ByteArrayOutputStream()

        val e = assertThrows(IOException::class.java) { stream.copyTo(received) }

        assertArrayEquals(content.copyOf(1000), received.toByteArray())
        assertEquals(FileErrorReason.CONNECTION_LOST, e.toFileError().reason)
        assertThrows(IOException::class.java) { stream.read() } // и дальше не «конец файла»
        stream.close()
        assertEquals(1, releaseCount)
        assertTrue(client.sendNoOp())
    }

    @Test
    fun serverFailure_isReadErrorWithItsReply() {
        server.transfer = { Transfer(size = 1000, reply = "451 Local error in processing.") }

        val e = assertThrows(IOException::class.java) { openStream().use { it.readBytes() } }

        assertEquals(FileError(FileErrorReason.OTHER, null, "451 Local error in processing."), e.toFileError())
    }

    // Сервер упал: закрыты оба соединения
    @Test
    fun serverGone_isReadError() {
        server.transfer = { Transfer(size = 1000, reply = null) }
        val stream = openStream()

        val e = assertThrows(IOException::class.java) { stream.readBytes() }

        assertEquals(FileErrorReason.CONNECTION_LOST, e.toFileError().reason)
        stream.close()
        assertEquals(1, releaseCount)
    }

    // Картинке хватило начала файла
    @Test
    fun closedBeforeEnd_isNotError() {
        server.transfer = { Transfer(size = 1000, reply = "426 Connection closed; transfer aborted.") }

        openStream().use { assertEquals(content[0].toInt() and 0xFF, it.read()) }

        assertEquals(1, releaseCount)
        assertTrue(client.sendNoOp())
    }

    // Посредник принял файл целиком, а нам отдал часть: сервер доволен, заметен только размер
    @Test
    fun size_lessIsError() {
        val ftpPath = Authority(
            Protocol.FTP, "127.0.0.1", 21, "user", Authority.DEFAULT_MODE, Authority.DEFAULT_ENCODING,
        ).createFtpRootPath()

        val e = assertThrows(IOException::class.java) { ftpPath.checkFtpReadSize(9, 10) }

        assertEquals(FileErrorReason.CONNECTION_LOST, e.toFileError().reason)
        ftpPath.checkFtpReadSize(10, 10)
        ftpPath.checkFtpReadSize(11, 10) // дописали, пока читали
        linuxPath("/sys/kernel/uevent_seqnum").checkFtpReadSize(4, 4096)
    }

    @Test
    fun channel_goesOnAfterLostConnection() {
        server.transfer = { offset ->
            if (offset == 0L) Transfer(size = 1000, reply = "426 Connection closed; transfer aborted.") else Transfer()
        }

        assertArrayEquals(content, openChannel().use { it.readAll() })
    }

    // Ни одного байта, а файл не кончился
    @Test
    fun channel_connectionLostAtOnce_isReadError() {
        server.transfer = { offset ->
            if (offset == 0L) Transfer() else Transfer(size = 0, reply = "426 Connection closed; transfer aborted.")
        }

        val e = assertThrows(IOException::class.java) { openChannel().use { it.readAll() } }

        assertEquals(FileErrorReason.CONNECTION_LOST, e.toFileError().reason)
    }

    @Test
    fun channel_failureAtEnd_isEnd() {
        server.transfer = { offset ->
            if (offset < content.size) Transfer() else Transfer(size = 0, reply = "451 Nothing to send.")
        }

        assertArrayEquals(content, openChannel().use { it.readAll() })
    }

    private fun connect() {
        client.connect(InetAddress.getLoopbackAddress(), server.port)
        assertTrue(client.login("user", "password"))
        client.enterLocalPassiveMode()
        assertTrue(client.setFileType(FTPClient.BINARY_FILE_TYPE))
    }

    private fun openStream(): InputStream {
        connect()
        return RetrievedFileInputStream(client.retrieveFileStream("/a.bin"), client) { ++releaseCount }
    }

    private fun openChannel(): FileByteChannel {
        connect()
        return FileByteChannel(client, { ++releaseCount }, "/a.bin", isAppend = false)
    }

    private fun FileByteChannel.readAll(): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocate(64 * 1024)
        while (read(buffer) != -1) {
            output.write(buffer.array(), 0, buffer.position())
            buffer.clear()
        }
        return output.toByteArray()
    }
}

// Сколько отдать с места, которое попросили, и что ответить; reply = null — закрыть и управляющее соединение
private class Transfer(val size: Int = Int.MAX_VALUE, val reply: String? = "226 Transfer complete.")

private class FtpServer(private val content: ByteArray) {
    private val loopback = InetAddress.getLoopbackAddress()
    private val controlServer = ServerSocket(0, 1, loopback)
    private val dataServer = ServerSocket(0, 1, loopback)

    val port: Int
        get() = controlServer.localPort

    @Volatile
    var transfer: (offset: Long) -> Transfer = { Transfer() }

    init {
        thread(isDaemon = true) { runCatching { serve() } }
    }

    private fun serve(): Unit = controlServer.accept().use { control ->
        val output = control.getOutputStream()
        fun reply(text: String) = output.write("$text\r\n".toByteArray())

        reply("220 Test")
        var offset = 0L
        for (line in control.getInputStream().bufferedReader().lineSequence()) {
            when (line.substringBefore(' ')) {
                "USER" -> reply("331 Password")
                "PASS" -> reply("230 Logged in")
                "PASV" -> reply("227 Passive (127,0,0,1,${dataServer.localPort shr 8},${dataServer.localPort and 0xFF}).")
                "SIZE" -> reply("213 ${content.size}")
                "REST" -> {
                    offset = line.substringAfter(' ').toLong()
                    reply("350 Restarting")
                }
                "RETR" -> {
                    reply("150 Opening")
                    val transfer = transfer(offset)
                    sendData(offset.toInt(), transfer.size)
                    offset = 0
                    reply(transfer.reply ?: return)
                }
                else -> reply("200 OK")
            }
        }
    }

    // Клиент может закрыть соединение, не дочитав часть
    private fun sendData(offset: Int, size: Int) {
        dataServer.accept().use { data ->
            runCatching { data.getOutputStream().write(content, offset, minOf(size, content.size - offset)) }
        }
    }

    fun close() {
        controlServer.close()
        dataServer.close()
    }
}
