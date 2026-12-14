/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.WeakHashMap
import javax.net.SocketFactory
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.noResponseError
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient

private val log = Logger("Ftp")

// Сколько ждать ответа: соединение, каждый ответ управляющего соединения, каждое чтение и каждая часть записи данных.
// Медленную связь не рвёт, только молчащую — как таймаут чтения SMB и SFTP
internal const val TIMEOUT_MILLIS = 30_000

// Клиент FTP, чьи соединения можно оборвать из другого потока: закрытие сокета будит запись, зависшую в нём, — её
// SO_TIMEOUT не ограничивает. Сокеты помнит фабрика: и управляющий, и данных, и у FTPS (execPROT меняет фабрику — она
// снова обёрнута)
interface AbortableFtpClient {
    val isCutOff: Boolean

    fun cutOff()
}

class PlainFtpClient : FTPClient(), AbortableFtpClient {
    private val sockets = SocketTracker()

    override val isCutOff: Boolean
        get() = sockets.isClosed

    init {
        setSocketFactory(null)
    }

    override fun setSocketFactory(factory: SocketFactory?) {
        super.setSocketFactory(sockets.wrap(factory))
    }

    override fun cutOff() {
        sockets.closeAll()
    }
}

class SecureFtpClient(isImplicit: Boolean) : FTPSClient(isImplicit), AbortableFtpClient {
    private val sockets = SocketTracker()

    override val isCutOff: Boolean
        get() = sockets.isClosed

    init {
        setSocketFactory(null)
    }

    override fun setSocketFactory(factory: SocketFactory?) {
        super.setSocketFactory(sockets.wrap(factory))
    }

    override fun cutOff() {
        sockets.closeAll()
    }
}

val FTPClient.isCutOff: Boolean
    get() = (this as? AbortableFtpClient)?.isCutOff == true

fun FTPClient.cutOff() {
    (this as? AbortableFtpClient)?.cutOff()
}

// Таймаут оставляет соединение в неизвестном состоянии: оно обрывается и в пул не вернётся (releaseClient), а ошибка —
// не InterruptedIOException
@Throws(IOException::class)
internal inline fun <R> FTPClient.cutOffOnTimeout(block: () -> R): R =
    try {
        block()
    } catch (e: SocketTimeoutException) {
        cutOff()
        throw noResponseError(TIMEOUT_MILLIS.toLong(), e)
    }

private class SocketTracker {
    private val sockets = Collections.newSetFromMap(WeakHashMap<Socket, Boolean>())

    @Volatile
    var isClosed = false
        private set

    fun wrap(factory: SocketFactory?): SocketFactory = TrackingSocketFactory(factory ?: getDefault(), this)

    fun track(socket: Socket): Socket {
        synchronized(sockets) { sockets += socket }
        if (isClosed) socket.closeQuietly()
        return socket
    }

    fun closeAll() {
        isClosed = true
        synchronized(sockets) { sockets.toList() }.forEach { it.closeQuietly() }
    }

    private fun Socket.closeQuietly() {
        try {
            close()
        } catch (e: IOException) {
            log.d(e) { "Сокет FTP не закрыт" }
        }
    }

    private fun getDefault(): SocketFactory = SocketFactory.getDefault()
}

private class TrackingSocketFactory(
    private val factory: SocketFactory,
    private val tracker: SocketTracker,
) : SocketFactory() {
    override fun createSocket(): Socket = tracker.track(factory.createSocket())

    override fun createSocket(host: String, port: Int): Socket = tracker.track(factory.createSocket(host, port))

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        tracker.track(factory.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket = tracker.track(factory.createSocket(host, port))

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        tracker.track(factory.createSocket(address, port, localAddress, localPort))
}
