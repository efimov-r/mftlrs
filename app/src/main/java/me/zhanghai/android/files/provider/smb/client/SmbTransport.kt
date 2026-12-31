/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.smb.client

import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMB2Packet
import com.hierynomus.protocol.transport.PacketHandlers
import com.hierynomus.protocol.transport.PacketReceiver
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.protocol.transport.TransportLayer
import com.hierynomus.smb.SMBBuffer
import com.hierynomus.smb.SMBPacket
import com.hierynomus.smb.SMBPacketData
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.connection.ConnectionAccessor
import com.hierynomus.smbj.connection.SMBPacketSerializer
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.transport.tcp.direct.DirectTcpTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.noResponseError
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

private val log = Logger("Smb")

private val watchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private const val SILENCE_MILLIS = 60_000L

// Срок одного запроса, если на другие сервер отвечает. Больше SILENCE_MILLIS: о молчании первым узнаёт транспорт
internal const val SMB_REQUEST_TIMEOUT_MILLIS = 70_000L

// Место PreviousSessionId в запросе входа: заголовок — 64 байта и ещё 16 до поля ([MS-SMB2] 2.2.5)
private const val PREVIOUS_SESSION_ID_OFFSET = 64 + 16

internal fun newSmbClient(): SMBClient =
    SMBClient(
        SmbConfig.builder()
            .withTimeout(SMB_REQUEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            .withTransportLayerFactory { handlers, config ->
                val connection = handlers.receiver as Connection
                SmbTransport(handlers, config.socketFactory, config.soTimeout, SILENCE_MILLIS) { messageId ->
                    ConnectionAccessor.isUnanswered(connection, messageId)
                }
            }
            .build(),
    )

// Вход взамен оборвавшегося сеанса. Сервер мог не узнать об обрыве и всё ещё держит файлы, которые тот открыл: их не
// удалить и не записать заново. Прежний сеанс того же пользователя он закроет сам, увидев номер
internal fun Connection.authenticate(context: AuthenticationContext, previousSessionId: Long): Session {
    val transport = ConnectionAccessor.getTransport(this) as SmbTransport
    transport.previousSessionId = previousSessionId
    try {
        return authenticate(context)
    } finally {
        transport.previousSessionId = 0
    }
}

// Транспорт smbj, который закрывает соединение сразу — и при обрыве, и когда сервер замолчал. Сам smbj после обрыва
// сначала прощается с сервером (до 60 с на каждую общую папку), всё это время соединение числится живым, а если его
// делят два входа — остаётся живым навсегда. Молчание он не замечает вовсе
internal class SmbTransport(
    handlers: PacketHandlers<SMBPacketData<*>, SMBPacket<*, *>>,
    socketFactory: SocketFactory,
    soTimeout: Int,
    private val silenceMillis: Long,
    private val isUnanswered: (messageId: Long) -> Boolean,
) : TransportLayer<SMBPacket<*, *>>, PacketReceiver<SMBPacketData<*>> {
    private val receiver = handlers.receiver
    private val transport = DirectTcpTransport(
        CapturingSocketFactory(socketFactory) { socket = it },
        soTimeout,
        PacketHandlers(Serializer(), this, handlers.packetFactory),
    )

    @Volatile
    private var socket: Socket? = null
    @Volatile
    private var silence: TransportException? = null

    @Volatile
    var previousSessionId = 0L // 0 — прежнего сеанса нет

    private val lock = Any()
    private val unanswered = mutableSetOf<Long>() // номера запросов, на которые сервер ещё никак не отозвался
    private var lastResponseNanos = 0L // или первый запрос после тишины. nanoTime — без сна телефона
    private var watch: Job? = null

    override fun connect(remoteAddress: InetSocketAddress) = transport.connect(remoteAddress)

    override fun isConnected(): Boolean = socket?.let { it.isConnected && !it.isClosed } ?: false

    override fun write(packet: SMBPacket<*, *>) {
        expectResponse(packet)

        try {
            transport.write(packet)
        } catch (e: TransportException) {
            throw silence ?: e // запись застряла, и её оборвали мы
        }
    }

    // Не transport.disconnect(): он ждёт конца записи, а замолчавший сервер может не принять её никогда. Закрытый сокет
    // обрывает и запись, и чтение: поток чтения уходит в handleError и раздаёт ошибку всем, кто ещё ждёт ответа
    override fun disconnect() {
        try {
            socket?.close()
        } catch (e: IOException) {
            log.d(e) { "SMB: сокет не закрылся" }
        }
    }

    override fun handle(packet: SMBPacketData<*>) {
        try {
            receiver.handle(packet)
        } finally {
            synchronized(lock) {
                lastResponseNanos = System.nanoTime()
                unanswered.removeAll { !isUnanswered(it) }
            }
        }
    }

    override fun handleError(t: Throwable) {
        disconnect() // раньше ошибки у ждущих: «Повторить» сразу откроет новое соединение
        receiver.handleError(silence ?: t)
    }

    private fun expectResponse(packet: SMBPacket<*, *>) {
        val header = (packet as? SMB2Packet)?.header ?: return
        when (header.message) {
            SMB2MessageCommandCode.SMB2_CHANGE_NOTIFY, // ответ — когда папка изменится
            SMB2MessageCommandCode.SMB2_CANCEL, // ответа не бывает
            -> return
            else -> {}
        }

        synchronized(lock) {
            if (unanswered.isEmpty()) lastResponseNanos = System.nanoTime()
            unanswered += header.messageId
            if (watch == null) watch = watchScope.launch { closeOnSilence() }
        }
    }

    private suspend fun closeOnSilence() {
        while (true) {
            val leftNanos = synchronized(lock) {
                if (unanswered.isEmpty() || !isConnected) {
                    watch = null
                    return
                }
                TimeUnit.MILLISECONDS.toNanos(silenceMillis) - (System.nanoTime() - lastResponseNanos)
            }
            if (leftNanos <= 0) break
            delay(TimeUnit.NANOSECONDS.toMillis(leftNanos) + 1)
        }

        silence = TransportException(noResponseError(silenceMillis))
        disconnect()
    }

    // SMB2SessionSetup.setPreviousSessionId() не годится: на SMB 3 он ставит и флаг «ещё одно соединение того же
    // сеанса». Номер — прямо в буфер: по нему же smbj считает хеш входа
    private inner class Serializer : SMBPacketSerializer() {
        override fun write(packet: SMBPacket<*, *>): SMBBuffer {
            val buffer = super.write(packet)
            val header = (packet as? SMB2Packet)?.header
            if (previousSessionId != 0L && header?.message == SMB2MessageCommandCode.SMB2_SESSION_SETUP) {
                val end = buffer.wpos()
                buffer.wpos(header.headerStartPosition + PREVIOUS_SESSION_ID_OFFSET)
                buffer.putLong(previousSessionId)
                buffer.wpos(end)
            }
            return buffer
        }
    }
}

// DirectTcpTransport свой сокет не отдаёт
private class CapturingSocketFactory(
    private val factory: SocketFactory,
    private val onCreated: (Socket) -> Unit,
) : SocketFactory() {
    override fun createSocket(): Socket = factory.createSocket().also(onCreated)

    override fun createSocket(host: String, port: Int): Socket = factory.createSocket(host, port).also(onCreated)

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        factory.createSocket(host, port, localHost, localPort).also(onCreated)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        factory.createSocket(host, port).also(onCreated)

    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress, localPort: Int): Socket =
        factory.createSocket(host, port, localHost, localPort).also(onCreated)
}
