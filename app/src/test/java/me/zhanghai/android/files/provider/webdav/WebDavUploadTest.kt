/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.webdav

import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.exception.HttpException
import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.provider.webdav.client.FileByteChannel
import me.zhanghai.android.files.provider.webdav.client.PatchSupport
import me.zhanghai.android.files.provider.webdav.client.putCompat
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread

// Загрузка на настоящий, но крошечный HTTP-сервер: ответ — после всего файла, как у серверов WebDAV
class WebDavUploadTest {
    private val serverSocket = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val received = ByteArrayOutputStream()
    private val client = OkHttpClient.Builder().followRedirects(false).build()

    @After
    fun closeServer() {
        serverSocket.close()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    @Test
    fun accepted_wholeFileSent() {
        val stream = upload("201 Created")
        val data = ByteArray(100_000) { it.toByte() }
        stream.write(data)
        stream.close()
        stream.close()

        assertArrayEquals(data, received.toByteArray())
    }

    @Test
    fun refusedOnClose_ioExceptionWithReason() {
        val e = closeAndCatch(upload("507 Insufficient Storage"))

        assertEquals(FileErrorReason.NO_SPACE, e.toFileError().reason)
        assertEquals(507, (e.cause as HttpException).code)
    }

    // ForeignCopyMove после неудачного close() закрывает ещё раз: ни второй ошибки, ни «closed» вместо первой
    @Test
    fun secondCloseAfterRefusal_doesNothing() {
        val stream = upload("507 Insufficient Storage")
        closeAndCatch(stream)

        stream.close()
    }

    @Test
    fun refusedOnClose_typeByCode() {
        assertTrue(closeAndCatch(upload("403 Forbidden")) is AccessDeniedException)
    }

    // 409 у PUT — нет папки назначения: не «уже существует», иначе вышло бы окно конфликта
    @Test
    fun conflict_isMissingDirectory() {
        val e = closeAndCatch(upload("409 Conflict"))

        assertTrue(e is NoSuchFileException)
        assertEquals("folder", e.toFileError("/sdcard/a.bin", "/folder").fileName)
    }

    @Test
    fun channel_refusedOnClose_ioException() {
        serve("507 Insufficient Storage")
        val channel = FileByteChannel(resource(), FILE, PatchSupport.NONE, false)
        channel.write(ByteBuffer.wrap(ByteArray(10)))
        try {
            channel.close()
            fail()
        } catch (e: IOException) {
            assertTrue(e is FileSystemException)
            assertEquals(FileErrorReason.NO_SPACE, e.toFileError().reason)
        }
        channel.close()
    }

    @Test
    fun channel_readRefused_typeByCode() {
        serve("403 Forbidden")
        val channel = FileByteChannel(resource(), FILE, PatchSupport.NONE, false)
        try {
            channel.read(ByteBuffer.allocate(10))
            fail()
        } catch (e: IOException) {
            assertTrue(e is AccessDeniedException)
        }
    }

    private fun resource() =
        DavResource(client, "http://${serverSocket.inetAddress.hostAddress}:${serverSocket.localPort}$FILE".toHttpUrl())

    private fun upload(status: String): OutputStream {
        serve(status)
        return FileSystemExceptionOutputStream(resource().putCompat(), FILE)
    }

    private fun closeAndCatch(stream: OutputStream): FileSystemException {
        stream.write(ByteArray(10))
        try {
            stream.close()
        } catch (e: FileSystemException) {
            return e
        }
        throw AssertionError("No exception")
    }

    // Один запрос: заголовки, тело частями (chunked) — и ответ
    private fun serve(status: String) {
        thread(isDaemon = true) {
            serverSocket.accept().use { socket ->
                val input = socket.getInputStream().buffered()
                val headers = generateSequence { input.readLine().takeIf { it.isNotEmpty() } }.toList()
                if (headers.any { it.equals("Transfer-Encoding: chunked", ignoreCase = true) }) input.readChunks()
                val body = "<html>$status</html>"
                socket.getOutputStream().run {
                    write("HTTP/1.1 $status\r\nContent-Type: text/html\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                    flush()
                }
                input.read() // пока клиент не закроет соединение
            }
        }
    }

    private fun InputStream.readChunks() {
        while (true) {
            val size = readLine().toInt(16)
            repeat(size) { received.write(read()) }
            readLine()
            if (size == 0) return
        }
    }

    private fun InputStream.readLine(): String {
        val line = StringBuilder()
        while (true) {
            val byte = read()
            if (byte == -1 || byte == '\n'.code) return line.trimEnd('\r').toString()
            line.append(byte.toChar())
        }
    }

    private companion object {
        const val FILE = "/folder/a.bin"
    }
}
