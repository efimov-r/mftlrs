/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.smb.client

import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.fileinformation.FileStandardInformation
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.io.ByteChunkProvider
import com.hierynomus.smbj.share.File
import com.hierynomus.smbj.share.FileAccessor
import me.zhanghai.android.files.provider.common.AbstractFileByteChannel
import me.zhanghai.android.files.provider.common.EMPTY
import me.zhanghai.android.files.provider.common.map
import me.zhanghai.android.files.util.closeSafe
import me.zhanghai.android.files.util.findCauseByClass
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.channels.AsynchronousCloseException
import java.nio.channels.ClosedByInterruptException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class FileByteChannel(
    private val file: File,
    isAppend: Boolean
// Cancelling reads leads to TransportException: Received response with unknown sequence number
) : AbstractFileByteChannel(
    isAppend,
    shouldCancelRead = false,
    maxPendingReads = MAX_PENDING_READS,
    maxReadRequestSize = MAX_READ_SIZE,
    readTimeoutMillis = READ_TIMEOUT_MILLIS,
    maxPendingWriteBytes = MAX_PENDING_WRITE_BYTES,
    maxWriteRequestSize = MAX_WRITE_SIZE,
) {
    @Throws(IOException::class)
    override fun onReadAsync(position: Long, size: Int, timeoutMillis: Long): Future<ByteBuffer> =
        try {
            FileAccessor.readAsync(file, position, size)
        } catch (e: SMBRuntimeException) {
            throw e.toIOException()
        }
            .map(
                { response ->
                    when (response.header.statusCode) {
                        NtStatus.STATUS_END_OF_FILE.value -> {
                            return@map ByteBuffer::class.EMPTY
                        }
                        NtStatus.STATUS_SUCCESS.value -> {}
                        else -> throw SMBApiException(response.header, "Read failed for $this")
                            .toIOException()
                    }
                    val data = response.data
                    if (data.isEmpty()) {
                        return@map ByteBuffer::class.EMPTY
                    }
                    val length = data.size.coerceAtMost(size)
                    ByteBuffer.wrap(data, 0, length)
                }, { e ->
                    ExecutionException(SMBRuntimeException(e).toIOException())
                }
            )

    @Throws(IOException::class)
    override fun onWrite(position: Long, source: ByteBuffer) {
        var writePosition = position
        while (source.hasRemaining()) {
            // Each request must finish within the write timeout (60 s by default), so keep requests small enough
            // for slow links.
            val chunk = source.duplicate()
            chunk.limit(chunk.position() + chunk.remaining().coerceAtMost(MAX_WRITE_SIZE))
            val bytesWritten = try {
                file.write(ByteBufferChunkProvider(chunk, writePosition))
            } catch (e: SMBRuntimeException) {
                throw e.toIOException()
            }
            if (bytesWritten <= 0) {
                throw IOException("Server wrote no bytes for $this")
            }
            source.position(source.position() + bytesWritten)
            writePosition += bytesWritten
        }
    }

    @Throws(IOException::class)
    override fun onWriteAsync(position: Long, source: ByteBuffer): WriteResponse {
        // smbj may serialize the request after returning, so it must not see the caller's buffer.
        val data = ByteArray(source.remaining())
        source.get(data)
        // Fails if the server wrote fewer bytes than sent.
        val future = try {
            file.writeAsync(data, position, 0, data.size)
        } catch (e: SMBRuntimeException) {
            throw e.toIOException()
        }
        return WriteResponse {
            try {
                future.get(WRITE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: TimeoutException) {
                throw IOException("Write timed out for $this", e)
            } catch (e: ExecutionException) {
                when (val cause = e.cause) {
                    is SMBRuntimeException -> throw cause.toIOException()
                    is IOException -> throw cause
                    else -> throw IOException(cause ?: e)
                }
            }
        }
    }

    @Throws(IOException::class)
    override fun onReadTimeout() {
        // Force: closing sessions nicely would wait for the server too. A closed connection is dropped from the pool.
        file.diskShare.treeConnect.session.connection.close(true)
    }

    @Throws(IOException::class)
    override fun onTruncate(size: Long) {
        try {
            file.setLength(size)
        } catch (e: SMBRuntimeException) {
            throw e.toIOException()
        }
    }

    @Throws(IOException::class)
    override fun onSize(): Long =
        try {
            file.getFileInformation(FileStandardInformation::class.java).endOfFile
        } catch (e: SMBRuntimeException) {
            throw e.toIOException()
        }

    @Throws(IOException::class)
    override fun onForce(metaData: Boolean) {
        try {
            file.flush()
        } catch (e: SMBRuntimeException) {
            throw e.toIOException()
        }
    }

    private fun SMBRuntimeException.toIOException(): IOException =
        when {
            findCauseByClass<SMBApiException>()
                .let { it != null && it.status == NtStatus.STATUS_FILE_CLOSED } -> {
                setClosed()
                AsynchronousCloseException().apply { initCause(this@toIOException) }
            }
            findCauseByClass<InterruptedException>() != null -> {
                closeSafe()
                ClosedByInterruptException().apply { initCause(this@toIOException) }
            }
            else -> IOException(this)
        }

    @Throws(IOException::class)
    override fun onClose() {
        try {
            file.close()
        } catch (e: SMBRuntimeException) {
            throw when {
                e.findCauseByClass<InterruptedException>() != null ->
                    InterruptedIOException().apply { initCause(e) }
                else -> IOException(e)
            }
        }
    }

    private class ByteBufferChunkProvider(
        private val buffer: ByteBuffer,
        offset: Long
    ) : ByteChunkProvider() {
        init {
            this.offset = offset
        }

        override fun isAvailable(): Boolean = buffer.hasRemaining()

        override fun bytesLeft(): Int = buffer.remaining()

        override fun prepareWrite(maxBytesToPrepare: Int) {}

        override fun getChunk(chunk: ByteArray): Int {
            val length = chunk.size.coerceAtMost(buffer.remaining())
            buffer.get(chunk, 0, length)
            return length
        }
    }

    companion object {
        private const val MAX_WRITE_SIZE = 256 * 1024

        // 16 credits in flight; smbj asks the server to keep 512 available.
        private const val MAX_PENDING_WRITE_BYTES = 4 * MAX_WRITE_SIZE

        // Same as the default write timeout of smbj.
        private const val WRITE_TIMEOUT_MILLIS = 60_000L

        // 256 KiB, like writes, so that a response fits in READ_TIMEOUT_MILLIS down to about 9 KB/s.
        private const val MAX_READ_SIZE = 256 * 1024

        // 4 MiB, i.e. 64 credits, in flight out of the 512 smbj asks the server to keep.
        private const val MAX_PENDING_READS = 16

        private const val READ_TIMEOUT_MILLIS = 30_000L
    }
}
