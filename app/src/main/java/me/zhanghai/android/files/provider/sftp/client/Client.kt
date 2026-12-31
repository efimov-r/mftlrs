/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.sftp.client

import android.os.SystemClock
import java8.nio.channels.SeekableByteChannel
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedSeekableByteChannel
import me.zhanghai.android.files.provider.common.ServerCheckResult
import me.zhanghai.android.files.provider.common.ServerResponses
import me.zhanghai.android.files.provider.common.StorageSpace
import me.zhanghai.android.files.provider.common.UnknownServerException
import me.zhanghai.android.files.util.closeSafe
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.keepalive.KeepAliveRunner
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.PacketType
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.userauth.UserAuthException
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import java8.nio.file.Path as Java8Path

private val log = Logger("Sftp")

private const val STATVFS_EXTENSION = "statvfs@openssh.com"
private const val STATVFS_TIMEOUT_MILLIS = 5000L

private const val KEEP_ALIVE_INTERVAL_SECONDS = 15
private const val KEEP_ALIVE_MAX_COUNT = 4

// sshj's default of 2 MiB counts the bytes queued along the way too, and caps reading at about 14 MB/s on Wi-Fi where
// SMB reaches the network's 22. With 8 MiB the window never limits: the read-ahead (16 requests of about 255 KiB in
// FileByteChannel) does, so the channel buffer holds at most about 4 MB. OpenSSH doesn't queue channel data beyond its
// socket, so the keepalive reply isn't held behind it: no disconnect at 12 KB/s. Must stay below the channel buffer's
// 16 MiB (Config.maxCircularBufferSize).
private const val CHANNEL_WINDOW_SIZE = 8L * 1024 * 1024

object Client {
    @Volatile
    lateinit var authenticator: Authenticator

    @Volatile
    lateinit var hostKeyStore: HostKeyStore

    private val clients = mutableMapOf<Authority, SFTPClient>()

    private val directoryFileAttributesCache =
        Collections.synchronizedMap(WeakHashMap<Path, FileAttributes>())

    @Throws(ClientException::class)
    fun access(path: Path, flags: Set<OpenMode>) {
        val file = open(path, flags, FileAttributes.EMPTY)
        try {
            file.close()
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun lstat(path: Path): FileAttributes {
        val client = getClient(path.authority)
        synchronized(directoryFileAttributesCache) {
            directoryFileAttributesCache[path]?.let {
                return it.also { directoryFileAttributesCache -= path }
            }
        }
        return try {
            ServerResponses.recordShort(path.authority) { client.lstat(path.remotePath) }
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun mkdir(path: Path, attributes: FileAttributes) {
        val client = getClient(path.authority)
        try {
            client.sftpEngine.makeDir(path.remotePath, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(ClientException::class)
    private fun open(path: Path, flags: Set<OpenMode>, attributes: FileAttributes): RemoteFile {
        val client = getClient(path.authority)
        return try {
            client.open(path.remotePath, flags, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun openByteChannel(
        path: Path,
        flags: Set<OpenMode>,
        attributes: FileAttributes
    ): SeekableByteChannel {
        val file = open(path, flags, attributes)
        return NotifyEntryModifiedSeekableByteChannel(
            FileByteChannel(file, flags.contains(OpenMode.APPEND)), path as Java8Path
        )
    }

    @Throws(ClientException::class)
    fun readlink(path: Path): String {
        val client = getClient(path.authority)
        return try {
            client.readlink(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun realpath(path: Path): Path {
        val client = getClient(path.authority)
        val realPath = try {
            client.canonicalize(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        return path.resolve(realPath)
    }

    @Throws(ClientException::class)
    fun remove(path: Path) {
        val attributes = lstat(path)
        val isDirectory = attributes.type == FileMode.Type.DIRECTORY
        if (isDirectory) {
            rmdir(path)
        } else {
            unlink(path)
        }
    }

    // Note that unlike POSIX rename(), this won't overwrite an existing file.
    @Throws(ClientException::class)
    fun rename(path: Path, newPath: Path) {
        if (newPath.authority != path.authority) {
            throw ClientException(
                SFTPException(Response.StatusCode.FAILURE, "Paths aren't on the same authority")
            )
        }
        val client = getClient(path.authority)
        try {
            client.rename(path.remotePath, newPath.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        directoryFileAttributesCache -= newPath
        LocalWatchService.onEntryDeleted(path as Java8Path)
        LocalWatchService.onEntryCreated(newPath as Java8Path)
    }

    @Throws(ClientException::class)
    fun rmdir(path: Path) {
        val client = getClient(path.authority)
        try {
            client.rmdir(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(ClientException::class)
    fun scandir(path: Path): List<Path> {
        val client = getClient(path.authority)
        val files = try {
            client.ls(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        ServerResponses.record(path.authority)
        return files.map { file ->
            // The attributes here are from lstat().
            // https://github.com/openssh/openssh-portable/blob/71241fc05db4bbb11bb29340b44b92e2575373d8/sftp-server.c#L1110
            path.resolve(file.name).also { directoryFileAttributesCache[it] = file.attributes }
        }
    }

    @Throws(ClientException::class)
    fun setstat(path: Path, attributes: FileAttributes) {
        val client = getClient(path.authority)
        try {
            client.setattr(path.remotePath, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryModified(path as Java8Path)
    }

    @Throws(ClientException::class)
    fun stat(path: Path): FileAttributes {
        val client = getClient(path.authority)
        synchronized(directoryFileAttributesCache) {
            directoryFileAttributesCache[path]?.let {
                if (it.type != FileMode.Type.SYMLINK) {
                    return it.also { directoryFileAttributesCache -= path }
                }
            }
        }
        return try {
            ServerResponses.recordShort(path.authority) { client.stat(path.remotePath) }
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    // Free space of the file system the path is on (mftlrs): the statvfs@openssh.com extension; null if the server
    // doesn't support it.
    @Throws(ClientException::class)
    fun getSpace(path: Path): StorageSpace? =
        try {
            val client = getClient(path.authority)
            ServerResponses.recordShort(path.authority) { statvfs(client, path.remotePath) }
        } catch (e: IOException) {
            throw ClientException(e)
        }

    // The request is sent without asking the engine whether the extension is supported: a server
    // without it replies with a status, which is null here.
    @Throws(IOException::class)
    private fun statvfs(client: SFTPClient, remotePath: String): StorageSpace? {
        val engine = client.sftpEngine
        val request = engine.newExtendedRequest(STATVFS_EXTENSION).putString(remotePath)
        val response = engine.request(request).retrieve(STATVFS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        if (response.type != PacketType.EXTENDED_REPLY) {
            return null
        }
        // struct statvfs: f_bsize, f_frsize, f_blocks, f_bfree, f_bavail, …
        response.readUInt64()
        val fragmentSize = response.readUInt64()
        val blocks = response.readUInt64()
        response.readUInt64()
        val availableBlocks = response.readUInt64()
        return StorageSpace(blocks * fragmentSize, availableBlocks * fragmentSize)
    }

    @Throws(ClientException::class)
    fun symlink(link: Path, target: String) {
        val client = getClient(link.authority)
        try {
            client.symlink(link.remotePath, target)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        LocalWatchService.onEntryCreated(link as Java8Path)
    }

    @Throws(ClientException::class)
    fun unlink(path: Path) {
        val client = getClient(path.authority)
        try {
            client.rm(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(ClientException::class)
    private fun getClient(authority: Authority): SFTPClient {
        synchronized(clients) {
            var client = clients[authority]
            if (client != null) {
                if (client.sftpEngine.subsystem.isOpen) {
                    return client
                } else {
                    client.closeSafe()
                    clients -= authority
                }
            }
            val authentication = authenticator.getAuthentication(authority)
                ?: throw ClientException(UnknownServerException(authority))
            client = connect(authority, authentication).newSFTPClient()
            clients[authority] = client
            return client
        }
    }

    // Check connection (mftlrs): a new SSH connection besides the shared one, so that the host key and sign-in are
    // checked anew; reads the directory and closes. Returns whether the path is a file rather than a directory, the
    // free space (statvfs) and the time of the stat as the response time.
    @Throws(ClientException::class)
    fun checkConnection(path: Path, authentication: Authentication): ServerCheckResult {
        val sshClient = connect(path.authority, authentication)
        try {
            sshClient.newSFTPClient().use { sftpClient ->
                val startMillis = SystemClock.elapsedRealtime()
                val attributes = sftpClient.statExistence(path.remotePath)
                val responseMillis = SystemClock.elapsedRealtime() - startMillis
                val isFile = attributes?.type == FileMode.Type.REGULAR
                if (!isFile) {
                    sftpClient.ls(path.remotePath)
                }
                val space = try {
                    statvfs(sftpClient, path.remotePath)
                } catch (e: IOException) {
                    log.d(e) { "Свободное место на ${path.authority.host} не получено при проверке соединения" }
                    null
                }
                return ServerCheckResult(isFile, space, responseMillis)
            }
        } catch (e: IOException) {
            throw ClientException(e)
        } finally {
            sshClient.closeSafe()
        }
    }

    @Throws(ClientException::class)
    private fun connect(authority: Authority, authentication: Authentication): SSHClient {
        val hostKeyVerifier = StoreHostKeyVerifier(hostKeyStore)
        val config = SshAlgorithms.createConfig().apply { keepAliveProvider = KeepAliveProvider.KEEP_ALIVE }
        val sshClient = SSHClient(config).apply {
            addHostKeyVerifier(hostKeyVerifier)
            // A silently dead connection (network changed, phone asleep) is found and closed within about a minute, even
            // while idle, so that the client pool doesn't hand it out again.
            connection.keepAlive.keepAliveInterval = KEEP_ALIVE_INTERVAL_SECONDS
            (connection.keepAlive as? KeepAliveRunner)?.maxAliveCount = KEEP_ALIVE_MAX_COUNT
            connection.windowSize = CHANNEL_WINDOW_SIZE
        }
        try {
            sshClient.connect(authority.host, authority.port)
        } catch (e: IOException) {
            sshClient.closeSafe()
            // Host key changed: a message for people, shown by the file list and file jobs.
            hostKeyVerifier.changedException?.let { throw ClientException(it.userMessage, it) }
            // The server only offers algorithms disabled as insecure, see SshAlgorithms.
            e.sshAlgorithmsMismatch()?.let {
                throw ClientException(
                    application.getString(R.string.storage_edit_server_error_old_ssh_algorithms),
                    SshAlgorithmsMismatchException(it),
                )
            }
            throw ClientException(e)
        }
        try {
            sshClient.auth(authority.username, authentication.toAuthMethod())
        } catch (e: UserAuthException) {
            sshClient.closeSafe()
            throw ClientException(e)
        } catch (e: TransportException) {
            sshClient.closeSafe()
            throw ClientException(e)
        }
        log.d { "SFTP: соединение с ${authority.host}:${authority.port} открыто" }
        return sshClient
    }

    interface Path {
        val authority: Authority
        val remotePath: String
        fun resolve(other: String): Path
    }
}
