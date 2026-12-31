/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.smb.client

import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMB2Packet
import com.hierynomus.mssmb2.SMB2PacketData
import com.hierynomus.mssmb2.SMB2PacketFactory
import com.hierynomus.mssmb2.messages.SMB2SessionSetup
import com.hierynomus.protocol.transport.PacketFactory
import com.hierynomus.protocol.transport.PacketHandlers
import com.hierynomus.protocol.transport.PacketReceiver
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smb.SMBBuffer
import com.hierynomus.smb.SMBPacketData
import com.hierynomus.smbj.connection.SMBPacketSerializer
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.toFileError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import kotlin.concurrent.thread

// Настоящее соединение с крошечным сервером: он либо возвращает пакеты обратно, либо молчит
class SmbTransportTest {
    private val serverSocket = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private lateinit var serverSide: Socket

    private val unanswered = ConcurrentHashMap.newKeySet<Long>()
    private val failed = CountDownLatch(1)
    private val error = AtomicReference<Throwable>()
    private val connectedAtError = AtomicReference<Boolean>()

    private lateinit var transport: SmbTransport

    @After
    fun closeSockets() {
        transport.disconnect()
        serverSide.close()
        serverSocket.close()
    }

    // Иначе «Повторить» взял бы то же мёртвое соединение
    @Test
    fun serverClosed_disconnectedBeforeError() {
        connect(silenceMillis = LONG)
        assertTrue(transport.isConnected)

        serverSide.close()

        awaitError()
        assertEquals(false, connectedAtError.get())
        assertEquals(FileErrorReason.CONNECTION_LOST, error.get().toFileError().reason)
    }

    @Test
    fun silence_closedAsNoResponse() {
        connect(silenceMillis = SHORT)

        send(1)

        awaitError()
        assertEquals(false, connectedAtError.get())
        assertEquals(FileErrorReason.NO_RESPONSE, error.get().toFileError().reason)
    }

    // Сервер не забирает данные: запись стоит, и ни один срок ожидания ответа ещё не начался
    @Test
    fun silence_stuckWriteFails() {
        connect(silenceMillis = SHORT)

        val e = writeUntilError()

        assertEquals(FileErrorReason.NO_RESPONSE, e.toFileError().reason)
        awaitError()
    }

    // disconnect() у smbj ждал бы конца записи
    @Test
    fun disconnect_doesNotWaitForStuckWrite() {
        connect(silenceMillis = LONG)
        val writeError = AtomicReference<Throwable>()
        val writer = thread(isDaemon = true) { writeError.set(writeUntilError()) }
        Thread.sleep(SHORT) // запись заняла все буферы и встала

        val closer = thread(isDaemon = true) { transport.disconnect() }

        closer.join(WAIT)
        assertFalse(closer.isAlive)
        writer.join(WAIT)
        assertNotNull(writeError.get())
        awaitError() // остальным, кто ждёт ответа, — тоже
    }

    @Test
    fun answered_staysConnected() {
        connect(silenceMillis = SHORT)
        answerAll()

        send(1)
        Thread.sleep(3 * SHORT)

        assertNull(error.get())
        assertTrue(transport.isConnected)
    }

    // Сервер отвечает другим: он жив, просто думает над одним запросом
    @Test
    fun oneRequestUnanswered_staysConnectedWhileOthersAnswered() {
        connect(silenceMillis = SHORT)
        answerAll(except = 1)

        send(1)
        for (id in 2L..16L) {
            send(id)
            Thread.sleep(SHORT / 5)
        }
        assertNull(error.get())

        awaitError() // а теперь замолчал совсем
        assertEquals(FileErrorReason.NO_RESPONSE, error.get().toFileError().reason)
    }

    // Слежение за папкой: ответа нет, пока в папке ничего не меняется
    @Test
    fun changeNotify_staysConnected() {
        connect(silenceMillis = SHORT)

        send(1, SMB2MessageCommandCode.SMB2_CHANGE_NOTIFY)
        Thread.sleep(3 * SHORT)

        assertNull(error.get())
        assertTrue(transport.isConnected)
    }

    // Номер прежнего сеанса — без флага «ещё одно соединение того же сеанса», который ставит smbj; остальное на месте
    @Test
    fun previousSessionId_onlyItsFieldChanges() {
        connect(silenceMillis = LONG)

        transport.write(sessionSetup())
        val usual = receive()
        transport.previousSessionId = PREVIOUS_SESSION_ID
        transport.write(sessionSetup())
        val replacing = receive()
        send(1)
        val echo = receive()

        assertEquals(0L, usual.getLong(64 + 16))
        assertEquals(PREVIOUS_SESSION_ID, replacing.getLong(64 + 16))
        assertEquals(usual, replacing.putLong(64 + 16, 0))
        assertEquals(64 + 4, echo.capacity())
    }

    private fun sessionSetup(): SMB2Packet =
        SMB2SessionSetup(
            SMB2Dialect.SMB_3_1_1,
            EnumSet.of(SMB2SessionSetup.SMB2SecurityMode.SMB2_NEGOTIATE_SIGNING_ENABLED),
            emptySet(),
        ).apply { securityBuffer = byteArrayOf(1, 2, 3) }

    private fun receive(): ByteBuffer {
        val input = DataInputStream(serverSide.getInputStream())
        val packet = ByteArray(input.readInt()).also { input.readFully(it) }
        return ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun connect(silenceMillis: Long) {
        val receiver = object : PacketReceiver<SMBPacketData<*>> {
            override fun handle(packet: SMBPacketData<*>) {
                unanswered -= (packet as SMB2PacketData).header.messageId
            }

            override fun handleError(t: Throwable) {
                connectedAtError.set(transport.isConnected)
                error.set(t)
                failed.countDown()
            }
        }
        val packetFactory = object : PacketFactory<SMBPacketData<*>> {
            override fun read(data: ByteArray): SMBPacketData<*> = SMB2PacketFactory().read(data)

            override fun canHandle(data: ByteArray): Boolean = true
        }
        transport = SmbTransport(
            PacketHandlers(SMBPacketSerializer(), receiver, packetFactory),
            SocketFactory.getDefault(),
            soTimeout = 0,
            silenceMillis,
        ) { it in unanswered }
        transport.connect(InetSocketAddress(serverSocket.inetAddress, serverSocket.localPort))
        serverSide = serverSocket.accept()
    }

    private fun send(
        id: Long,
        command: SMB2MessageCommandCode = SMB2MessageCommandCode.SMB2_ECHO,
        payloadSize: Int = 4,
    ) {
        unanswered += id
        transport.write(TestPacket(id, command, payloadSize))
    }

    private fun writeUntilError(): Throwable {
        try {
            for (id in 1L..Long.MAX_VALUE) send(id, SMB2MessageCommandCode.SMB2_WRITE, 256 * 1024)
        } catch (e: TransportException) {
            return e
        }
        throw AssertionError("No exception")
    }

    // Пакет обратно, как есть: номер запроса — в заголовке
    private fun answerAll(except: Long? = null) {
        thread(isDaemon = true) {
            runCatching {
                val input = DataInputStream(serverSide.getInputStream())
                val output = serverSide.getOutputStream()
                while (true) {
                    val size = input.readInt()
                    val packet = ByteArray(size).also { input.readFully(it) }
                    if (SMB2PacketFactory().read(packet).header.messageId == except) continue
                    output.write(byteArrayOf(0, (size shr 16).toByte(), (size shr 8).toByte(), size.toByte()) + packet)
                }
            }
        }
    }

    private fun awaitError() = assertTrue(failed.await(WAIT, TimeUnit.MILLISECONDS))

    private class TestPacket(
        id: Long,
        command: SMB2MessageCommandCode,
        private val payloadSize: Int,
    ) : SMB2Packet(4, SMB2Dialect.SMB_2_1, command) {
        init {
            header.messageId = id
        }

        override fun writeTo(buffer: SMBBuffer) {
            buffer.putRawBytes(ByteArray(payloadSize))
        }
    }

    private companion object {
        const val SHORT = 500L
        const val LONG = 60_000L
        const val WAIT = 10_000L
        const val PREVIOUS_SESSION_ID = -0x123456789ABCDEFL
    }
}
