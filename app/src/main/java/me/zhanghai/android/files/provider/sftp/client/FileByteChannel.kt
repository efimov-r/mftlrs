/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.sftp.client

import me.zhanghai.android.files.provider.common.AbstractFileByteChannel
import me.zhanghai.android.files.provider.common.EMPTY
import me.zhanghai.android.files.provider.common.asFuture
import me.zhanghai.android.files.provider.common.map
import me.zhanghai.android.files.util.closeSafe
import me.zhanghai.android.files.util.findCauseByClass
import net.schmizz.sshj.connection.channel.ChannelAccessor
import net.schmizz.sshj.sftp.PacketType
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.RemoteFileAccessor
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.channels.AsynchronousCloseException
import java.nio.channels.ClosedByInterruptException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

class FileByteChannel(
    private val file: RemoteFile,
    isAppend: Boolean
) : AbstractFileByteChannel(
    isAppend,
    maxPendingReads = MAX_PENDING_READS,
    maxReadRequestSize = MAX_READ_SIZE,
    readTimeoutMillis = READ_TIMEOUT_MILLIS,
    maxPendingWriteBytes = MAX_PENDING_WRITE_BYTES,
    maxWriteRequestSize = MAX_WRITE_SIZE,
) {
    override fun onReadAsync(position: Long, size: Int, timeoutMillis: Long): Future<ByteBuffer> =
        try {
            RemoteFileAccessor.asyncRead(file, position, size)
        } catch (e: IOException) {
            throw e.maybeToSpecificException()
        }
            .asFuture()
            .map(
                { response ->
                    val dataLength: Int
                    when (response.type) {
                        PacketType.STATUS -> {
                            response.ensureStatusIs(Response.StatusCode.EOF)
                            return@map ByteBuffer::class.EMPTY
                        }
                        PacketType.DATA -> {
                            dataLength = response.readUInt32AsInt()
                        }
                        else -> throw SFTPException("Unexpected packet type ${response.type}")
                    }
                    if (dataLength == 0) {
                        return@map ByteBuffer::class.EMPTY
                    }
                    val length = dataLength.coerceAtMost(size)
                    ByteBuffer.wrap(response.array(), response.rpos(), length)
                }, { e ->
                    ((e as? ExecutionException)?.cause as? IOException)?.maybeToSpecificException()
                        ?.let { ExecutionException(it) } ?: e
                }
            )

    @Throws(IOException::class)
    override fun onWrite(position: Long, source: ByteBuffer) {
        // I don't think we are using native or read-only ByteBuffer, so just call array() here.
        var writePosition = position
        while (source.hasRemaining()) {
            // sshj sends each write as a single SFTP message, and servers are only required to accept messages of
            // about 34000 bytes.
            val length = source.remaining().coerceAtMost(MAX_WRITE_SIZE)
            try {
                file.write(writePosition, source.array(), source.arrayOffset() + source.position(), length)
            } catch (e: IOException) {
                throw e.maybeToSpecificException()
            }
            source.position(source.position() + length)
            writePosition += length
        }
    }

    @Throws(IOException::class)
    override fun onWriteAsync(position: Long, source: ByteBuffer): WriteResponse {
        val length = source.remaining()
        // The data is copied into the request packet before this returns.
        val promise = try {
            RemoteFileAccessor.asyncWrite(
                file, position, source.array(), source.arrayOffset() + source.position(), length
            )
        } catch (e: IOException) {
            throw e.maybeToSpecificException()
        }
        source.position(source.limit())
        val timeoutMillis = RemoteFileAccessor.getRequester(file).timeoutMs.toLong()
        return WriteResponse {
            try {
                promise.retrieve(timeoutMillis, TimeUnit.MILLISECONDS).ensureStatusPacketIsOK()
            } catch (e: IOException) {
                throw e.maybeToSpecificException()
            }
        }
    }

    override fun onReadTimeout() {
        // Kills the whole SSH connection without waiting for the server; the client pool then opens a new one.
        val subsystem = RemoteFileAccessor.getRequester(file).subsystem
        ChannelAccessor.getTransport(subsystem).die(SocketTimeoutException("No response from the server"))
    }

    @Throws(IOException::class)
    override fun onTruncate(size: Long) {
        try {
            file.setLength(size)
        } catch (e: IOException) {
            throw e.maybeToSpecificException()
        }
    }

    @Throws(IOException::class)
    override fun onSize(): Long =
        try{
            file.length()
        } catch (e: IOException) {
            throw e.maybeToSpecificException()
        }

    private fun IOException.maybeToSpecificException(): IOException =
        when {
            this is SFTPException && statusCode == Response.StatusCode.INVALID_HANDLE -> {
                setClosed()
                AsynchronousCloseException().apply { initCause(this@maybeToSpecificException) }
            }
            findCauseByClass<InterruptedException>() != null -> {
                closeSafe()
                ClosedByInterruptException().apply { initCause(this@maybeToSpecificException) }
            }
            else -> this
        }

    @Throws(IOException::class)
    override fun onClose() {
        try {
            file.close()
        } catch (e: SFTPException) {
            // NO_SUCH_FILE is returned when canceling an in-progress copy to SFTP server.
            if (e.statusCode != Response.StatusCode.NO_SUCH_FILE) {
                throw e
            }
        }
    }

    companion object {
        private const val MAX_WRITE_SIZE = 32 * 1024

        // 16 requests, as sshj itself keeps unconfirmed when uploading.
        private const val MAX_PENDING_WRITE_BYTES = 16 * MAX_WRITE_SIZE

        // As sshj itself reads ahead when downloading.
        private const val MAX_PENDING_READS = 16

        // OpenSSH returns at most 255 KiB anyway; a response fits in READ_TIMEOUT_MILLIS down to about 9 KB/s.
        private const val MAX_READ_SIZE = 256 * 1024

        private const val READ_TIMEOUT_MILLIS = 30_000L
    }
}
