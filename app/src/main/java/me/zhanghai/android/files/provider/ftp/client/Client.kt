/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.ftp.client

import android.os.SystemClock
import java8.nio.file.Path as Java8Path
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import java8.nio.channels.SeekableByteChannel
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.DelegateInputStream
import me.zhanghai.android.files.provider.common.DelegateOutputStream
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedOutputStream
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedSeekableByteChannel
import me.zhanghai.android.files.provider.common.ServerCheckResult
import me.zhanghai.android.files.provider.common.ServerResponses
import me.zhanghai.android.files.provider.common.UnknownServerException
import me.zhanghai.android.files.provider.common.WriteTimeoutOutputStream
import me.zhanghai.android.files.provider.common.noResponseError
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPClientConfig
import org.apache.commons.net.ftp.FTPCmd
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient

private val log = Logger("Ftp")

object Client {
    private val TIMESTAMP_FORMATTER =
        DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)
            .withChronology(IsoChronology.INSTANCE)
            .withZone(ZoneOffset.UTC)

    @Volatile
    lateinit var authenticator: Authenticator

    @Volatile
    lateinit var certificateStore: CertificateStore

    // The platform trust manager: system and user CAs, as allowed by the network security config.
    private val systemTrustManager: X509TrustManager by lazy {
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }
            .trustManagers
            .filterIsInstance<X509TrustManager>()
            .first()
    }

    private val clientPool = mutableMapOf<Authority, MutableList<FTPClient>>()

    private val directoryFilesCache = Collections.synchronizedMap(WeakHashMap<Path, FTPFile>())

    @Throws(IOException::class)
    private fun acquireClient(authority: Authority): FTPClient {
        while (true) {
            val client = acquireClientUnchecked(authority) ?: break
            if (!client.isConnected || client.isCutOff) {
                client.disconnectQuietly()
                continue
            }
            // The NOOP is also a short request for the response time (ServerResponses).
            val isAlive = try {
                ServerResponses.recordShort(authority) { client.sendNoOp() }
            } catch (e: SocketTimeoutException) {
                // The network is gone rather than this connection, and the other pooled ones would make us wait as
                // long each.
                log.w(e) { "FTP-сервер ${authority.host} не ответил: соединения пула закрыты" }
                client.cutOff()
                cutOffPooledClients(authority)
                false
            } catch (e: IOException) {
                log.d(e) { "Соединение из пула с ${authority.host} не отвечает, закрыто" }
                false
            }
            if (!isAlive) {
                closeClient(client)
                continue
            }
            return client
        }
        return createClient(authority)
    }

    private fun acquireClientUnchecked(authority: Authority): FTPClient? =
        synchronized(clientPool) {
            val pooledClients = clientPool[authority] ?: return null
            pooledClients.removeLastOrNull().also {
                if (pooledClients.isEmpty()) {
                    clientPool -= authority
                }
            }
        }

    private fun cutOffPooledClients(authority: Authority) {
        val pooledClients = synchronized(clientPool) { clientPool.remove(authority) } ?: return
        for (client in pooledClients) {
            client.cutOff()
            client.disconnectQuietly()
        }
    }

    // Check connection (mftlrs): a new client outside the pool, so that sign-in and the certificate are checked anew,
    // as a pooled client is reused while alive. The final listing reply is checked too: FTPClient returns an empty array
    // when the listing fails (no such directory, data connection refused). Returns whether the path is a file rather
    // than a directory, and the time of a NOOP as the response time; FTP doesn't tell free space.
    @Throws(IOException::class)
    fun checkConnection(path: Path, password: String): ServerCheckResult {
        val client = createClient(path.authority, password)
        try {
            val startMillis = SystemClock.elapsedRealtime()
            if (!FTPReply.isPositiveCompletion(client.noop())) {
                client.throwNegativeReplyCodeException()
            }
            val responseMillis = SystemClock.elapsedRealtime() - startMillis
            if (client.mlistFileCompat(path.remotePath)?.isFile == true) {
                return ServerCheckResult(isFile = true, responseMillis = responseMillis)
            }
            client.mlistDirCompat(path.remotePath) ?: client.throwNegativeReplyCodeException()
            if (!FTPReply.isPositiveCompletion(client.replyCode)) {
                client.throwNegativeReplyCodeException()
            }
            return ServerCheckResult(isFile = false, responseMillis = responseMillis)
        } finally {
            closeClient(client)
        }
    }

    @Throws(IOException::class)
    private fun createClient(
        authority: Authority,
        password: String = authenticator.getPassword(authority)
            ?: throw UnknownServerException(authority),
    ): FTPClient {
        val client = authority.protocol.createClient()
        // FTPS: system trust and host name, or a certificate accepted by people (CertificateStore).
        val trustManager = (client as? FTPSClient)?.let { ftpsClient ->
            StoreTrustManager(authority.host, authority.port, certificateStore, systemTrustManager)
                .also { ftpsClient.trustManager = it }
        }
        return try {
            client.cutOffOnTimeout { connectClient(client, authority, password) }
                .also { log.d { "FTP: соединение с ${authority.host}:${authority.port} открыто" } }
        } catch (e: IOException) {
            // Certificate rejected: a message for people, shown by the file list and file jobs.
            trustManager?.rejectedException?.let { throw IOException(it.userMessage, it) }
            throw e
        }
    }

    @Throws(IOException::class)
    private fun connectClient(client: FTPClient, authority: Authority, password: String): FTPClient {
        return client.apply {
            configure(FTPClientConfig(""))
            // This has to be set before connect().
            controlEncoding = authority.encoding
            listHiddenFiles = true
            // Without these FTPClient waits forever on a dead connection. Reads on the control connection use the
            // default timeout, reads on data connections the data timeout; writes are limited by
            // WriteTimeoutOutputStream.
            connectTimeout = TIMEOUT_MILLIS
            defaultTimeout = TIMEOUT_MILLIS
            setDataTimeout(Duration.ofMillis(TIMEOUT_MILLIS.toLong()))
            connect(authority.host, authority.port)
            try {
                if (!FTPReply.isPositiveCompletion(replyCode)) {
                    throwNegativeReplyCodeException()
                }
                if (!login(authority.username, password)) {
                    throwNegativeReplyCodeException()
                }
            } catch (t: Throwable) {
                disconnect()
                throw t
            }
            // This has to be called after connect() despite being entirely local.
            if (authority.mode == Mode.PASSIVE) {
                enterLocalPassiveMode()
            }
            try {
                if (this is FTPSClient) {
                    // @see https://datatracker.ietf.org/doc/html/rfc4217#section-9
                    execPBSZ(0)
                    execPROT("P")
                }
                if (!setFileType(FTPClient.BINARY_FILE_TYPE)) {
                    throwNegativeReplyCodeException()
                }
            } catch (t: Throwable) {
                closeClient(this)
                throw t
            }
        }
    }

    private fun releaseClient(authority: Authority, client: FTPClient) {
        if (!client.isConnected || client.isCutOff) {
            client.disconnectQuietly()
            return
        }
        // FIXME: Disconnect clients based on time.
        if (false) {
            closeClient(client)
            return
        }
        synchronized(clientPool) {
            clientPool.getOrPut(authority) { mutableListOf() } += client
        }
    }

    private fun closeClient(client: FTPClient) {
        if (!client.isCutOff) {
            try {
                client.logout()
            } catch (e: IOException) {
                log.d(e) { "Выход с FTP-сервера не выполнен" }
            }
        }
        client.disconnectQuietly()
    }

    private fun FTPClient.disconnectQuietly() {
        try {
            disconnect()
        } catch (e: IOException) {
            log.d(e) { "Отключение от FTP-сервера не выполнено" }
        }
    }

    private inline fun <R> useClient(authority: Authority, block: (FTPClient) -> R): R {
        val client = acquireClient(authority)
        try {
            return client.cutOffOnTimeout { block(client) }
        } finally {
            releaseClient(authority, client)
        }
    }

    @Throws(IOException::class)
    fun createDirectory(path: Path) {
        useClient(path.authority) { client ->
            if (!client.makeDirectory(path.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(IOException::class)
    fun createFile(path: Path) {
        storeFile(path).close()
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(IOException::class)
    fun delete(path: Path) {
        val file = listFile(path, true)
        delete(path, file.isDirectory)
    }

    @Throws(IOException::class)
    fun delete(path: Path, isDirectory: Boolean) {
        if (isDirectory) {
            deleteDirectory(path)
        } else {
            deleteFile(path)
        }
    }

    @Throws(IOException::class)
    fun deleteFile(path: Path) {
        useClient(path.authority) { client ->
            if (!client.deleteFile(path.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        directoryFilesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(IOException::class)
    fun deleteDirectory(path: Path) {
        useClient(path.authority) { client ->
            if (!client.removeDirectory(path.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        directoryFilesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(IOException::class)
    fun renameFile(source: Path, target: Path) {
        if (source.authority != target.authority) {
            throw IOException("Paths aren't on the same authority")
        }
        useClient(source.authority) { client ->
            if (!client.rename(source.remotePath, target.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        directoryFilesCache -= source
        directoryFilesCache -= target
        LocalWatchService.onEntryDeleted(source as Java8Path)
        LocalWatchService.onEntryCreated(target as Java8Path)
    }

    @Throws(IOException::class)
    fun retrieveFile(path: Path): InputStream {
        val authority = path.authority
        val client = acquireClient(authority)
        val inputStream = try {
            client.cutOffOnTimeout {
                client.retrieveFileStream(path.remotePath) ?: client.throwNegativeReplyCodeException()
            }
        } catch (t: Throwable) {
            releaseClient(authority, client)
            throw t
        }
        return CompletePendingCommandInputStream(inputStream, authority, client)
    }

    // The final reply is checked as in checkConnection(): FTPClient returns an empty array when the
    // listing fails, and a missing directory or a file would look like an empty directory.
    @Throws(IOException::class)
    fun listDirectory(path: Path): List<Path> {
        useClient(path.authority) { client ->
            val files = client.mlistDirCompat(path.remotePath)
                ?: client.throwNegativeReplyCodeException()
            if (!FTPReply.isPositiveCompletion(client.replyCode)) {
                client.throwNegativeReplyCodeException()
            }
            ServerResponses.record(path.authority)
            return files.mapNotNull { file ->
                if (file.name == "." || file.name == "..") {
                    return@mapNotNull null
                }
                path.resolve(file.name).also { directoryFilesCache[it] = file }
            }
        }
    }

    @Throws(IOException::class)
    fun listFileOrNull(path: Path, noFollowLinks: Boolean): FTPFile? =
        try {
            listFile(path, noFollowLinks)
        } catch (e: NegativeReplyCodeException) {
            null
        }

    @Throws(IOException::class)
    fun listFile(path: Path, noFollowLinks: Boolean): FTPFile {
        val file = listFileNoFollowLinks(path, noFollowLinks)
        if (!file.isSymbolicLink || noFollowLinks) {
            return file
        }
        val targetString = file.link ?: throw IOException("FTPFile.getLink() returned null: $file")
        val target = path.resolve(targetString)
        return listFileNoFollowLinks(target, false)
    }

    @Throws(IOException::class)
    private fun listFileNoFollowLinks(path: Path, preserveCacheForSymbolicLink: Boolean): FTPFile {
        synchronized(directoryFilesCache) {
            directoryFilesCache[path]?.let {
                if (!(it.isSymbolicLink && preserveCacheForSymbolicLink)) {
                    directoryFilesCache -= path
                }
                return it
            }
        }
        useClient(path.authority) { client ->
            return client.mlistFileCompat(path.remotePath)
                ?: client.throwNegativeReplyCodeException()
        }
    }

    @Throws(IOException::class)
    fun openByteChannel(path: Path, isAppend: Boolean): SeekableByteChannel {
        val authority = path.authority
        val client = acquireClient(authority)
        if (!client.hasFeature(FTPCmd.REST)) {
            throw IOException("Missing feature ${FTPCmd.REST.command}")
        }
        return NotifyEntryModifiedSeekableByteChannel(
            FileByteChannel(
                client, { releaseClient(authority, client) }, path.remotePath, isAppend
            ), path as Java8Path
        )
    }

    @Throws(IOException::class)
    fun setLastModifiedTime(path: Path, lastModifiedTime: Instant) {
        val lastModifiedTimeString = TIMESTAMP_FORMATTER.format(lastModifiedTime)
        useClient(path.authority) { client ->
            if (!client.setModificationTimeCompat(path.remotePath, lastModifiedTimeString)) {
                client.throwNegativeReplyCodeException()
            }
        }
        LocalWatchService.onEntryModified(path as Java8Path)
    }

    @Throws(IOException::class)
    fun storeFile(path: Path): OutputStream {
        val authority = path.authority
        val client = acquireClient(authority)
        val outputStream = try {
            client.cutOffOnTimeout {
                client.storeFileStream(path.remotePath) ?: client.throwNegativeReplyCodeException()
            }
        } catch (t: Throwable) {
            releaseClient(authority, client)
            throw t
        }
        val timedOutputStream = WriteTimeoutOutputStream(outputStream, TIMEOUT_MILLIS.toLong()) { client.cutOff() }
        return NotifyEntryModifiedOutputStream(
            CompletePendingCommandOutputStream(timedOutputStream, authority, client), path as Java8Path
        )
    }

    interface Path {
        val authority: Authority
        val remotePath: String
        fun resolve(other: String): Path
    }

    private class CompletePendingCommandInputStream(
        inputStream: InputStream,
        private val authority: Authority,
        private val client: FTPClient
    ) : DelegateInputStream(inputStream) {
        // Closing again would wait for a reply that never comes and put the client into the pool twice.
        private var isClosed = false

        @Throws(IOException::class)
        override fun read(): Int = client.cutOffOnTimeout { super.read() }

        @Throws(IOException::class)
        override fun read(b: ByteArray): Int = client.cutOffOnTimeout { super.read(b) }

        @Throws(IOException::class)
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            client.cutOffOnTimeout { super.read(b, off, len) }

        @Throws(IOException::class)
        override fun skip(n: Long): Long = client.cutOffOnTimeout { super.skip(n) }

        @Throws(IOException::class)
        override fun close() {
            if (isClosed) {
                return
            }
            isClosed = true
            try {
                super.close()
                // A cut-off client has no control connection to read the reply from.
                if (client.isCutOff) {
                    return
                }
                if (!client.cutOffOnTimeout { client.completePendingCommand() }) {
                    // We may close the input stream before the file is fully read (may happen when
                    // decoding images) and it will result in an error reported here, but that's
                    // totally fine.
                    log.d {
                        "Чтение файла с FTP-сервера завершилось ошибкой (поток мог быть закрыт раньше конца): " +
                            "${client.replyCode} ${client.replyString?.trim()}"
                    }
                }
            } finally {
                releaseClient(authority, client)
            }
        }
    }

    private class CompletePendingCommandOutputStream(
        outputStream: OutputStream,
        private val authority: Authority,
        private val client: FTPClient
    ) : DelegateOutputStream(outputStream) {
        // As above. A copy that failed on close does close the stream again.
        private var isClosed = false

        @Throws(IOException::class)
        override fun close() {
            if (isClosed) {
                return
            }
            isClosed = true
            try {
                super.close()
                if (client.isCutOff) {
                    throw noResponseError(TIMEOUT_MILLIS.toLong())
                }
                if (!client.cutOffOnTimeout { client.completePendingCommand() }) {
                    client.throwNegativeReplyCodeException()
                }
            } finally {
                releaseClient(authority, client)
            }
        }
    }
}
