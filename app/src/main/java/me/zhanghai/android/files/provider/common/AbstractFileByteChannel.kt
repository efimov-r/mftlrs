/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.common

import java8.nio.channels.SeekableByteChannel
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.util.closeSafe
import me.zhanghai.android.files.util.findCauseByClass
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonReadableChannelException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

abstract class AbstractFileByteChannel(
    private val isAppend: Boolean,
    private val shouldCancelRead: Boolean = true,
    private val joinCancelledRead: Boolean = false,
    // Read requests in flight while the file is read sequentially; 1 keeps a single read-ahead.
    private val maxPendingReads: Int = 1,
    // Size of a single read request; smaller requests keep readTimeoutMillis from expiring on slow links.
    private val maxReadRequestSize: Int = BUFFER_SIZE,
    // How long to wait for the response to the oldest read request before giving up with an IOException caused by
    // SocketTimeoutException and
    // calling onReadTimeout(); 0 waits as long as onReadAsync() does. The wait starts when this request is the next one
    // needed, so requests queued behind it don't eat into it.
    private val readTimeoutMillis: Long = 0,
    // Non-append writes are sent without waiting for their responses while at most this many bytes are unconfirmed,
    // via onWriteAsync(). 0 keeps every write synchronous via onWrite().
    private val maxPendingWriteBytes: Int = 0,
    // Size of a single onWriteAsync() request.
    private val maxWriteRequestSize: Int = Int.MAX_VALUE
) : ForceableChannel, SeekableByteChannel {
    private var position = 0L
    private val readBuffer = ReadBuffer()
    private val ioLock = Any()

    private val pendingWrites = ArrayDeque<PendingWrite>()
    private var pendingWriteBytes = 0L
    private var pendingWriteException: IOException? = null

    private var isOpen = true
    private val closeLock = Any()

    @Throws(IOException::class)
    final override fun read(destination: ByteBuffer): Int {
        ensureOpen()
        if (isAppend) {
            throw NonReadableChannelException()
        }
        val remaining = destination.remaining()
        if (remaining == 0) {
            return 0
        }
        return synchronized(ioLock) {
            awaitPendingWritesLocked()
            readBuffer.read(destination).also {
                if (it != -1) {
                    position += it
                }
            }
        }
    }

    protected open fun onReadAsync(
        position: Long,
        size: Int,
        timeoutMillis: Long
    ): Future<ByteBuffer> =
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.async(Dispatchers.IO) {
            withTimeout(timeoutMillis) {
                runInterruptible {
                    onRead(position, size)
                }
            }
        }
            .asFuture()

    @Throws(IOException::class)
    protected open fun onRead(position: Long, size: Int): ByteBuffer {
        throw NotImplementedError()
    }

    /**
     * Called when the server hasn't answered a read request within readTimeoutMillis. The connection is most likely
     * dead, so close it here, without waiting for the server, for the next operation to open a new one.
     */
    @Throws(IOException::class)
    protected open fun onReadTimeout() {}

    @Throws(IOException::class)
    final override fun write(source: ByteBuffer): Int {
        ensureOpen()
        val remaining = source.remaining()
        if (remaining == 0) {
            return 0
        }
        synchronized(ioLock) {
            if (isAppend) {
                onAppend(source)
                position = onSize()
            } else if (maxPendingWriteBytes > 0) {
                writeAsync(source)
            } else {
                onWrite(position, source)
                position += remaining - source.remaining()
            }
            return remaining
        }
    }

    @Throws(IOException::class)
    private fun writeAsync(source: ByteBuffer) {
        pendingWriteException?.let { throw it }
        while (source.hasRemaining()) {
            val length = source.remaining().coerceAtMost(maxWriteRequestSize)
            while (pendingWrites.isNotEmpty() && pendingWriteBytes + length > maxPendingWriteBytes) {
                awaitOldestPendingWrite()
            }
            val request = source.duplicate()
            request.limit(request.position() + length)
            val response = onWriteAsync(position, request)
            pendingWrites.addLast(PendingWrite(response, length))
            pendingWriteBytes += length
            source.position(source.position() + length)
            position += length
        }
    }

    @Throws(IOException::class)
    protected abstract fun onWrite(position: Long, source: ByteBuffer)

    /**
     * Send a write request for all of [source] without waiting for its response. The data must be copied or sent
     * before returning, because [source] may be reused afterwards.
     */
    @Throws(IOException::class)
    protected open fun onWriteAsync(position: Long, source: ByteBuffer): WriteResponse {
        throw NotImplementedError()
    }

    protected fun interface WriteResponse {
        /** Wait for the response, and throw if the write failed or was incomplete. */
        @Throws(IOException::class)
        fun await()
    }

    private class PendingWrite(val response: WriteResponse, val length: Int)

    @Throws(IOException::class)
    private fun awaitOldestPendingWrite() {
        val pendingWrite = pendingWrites.removeFirst()
        pendingWriteBytes -= pendingWrite.length
        try {
            pendingWrite.response.await()
        } catch (e: IOException) {
            if (pendingWriteException == null) {
                pendingWriteException = e
            }
            throw e
        }
    }

    /** Wait until all sent writes are confirmed, and throw if any of them failed. */
    @Throws(IOException::class)
    fun awaitPendingWrites() {
        ensureOpen()
        synchronized(ioLock) {
            awaitPendingWritesLocked()
        }
    }

    @Throws(IOException::class)
    private fun awaitPendingWritesLocked() {
        while (pendingWrites.isNotEmpty()) {
            awaitOldestPendingWrite()
        }
        pendingWriteException?.let { throw it }
    }

    @Throws(IOException::class)
    protected open fun onAppend(source: ByteBuffer) {
        val position = onSize()
        onWrite(position, source)
    }

    @Throws(IOException::class)
    final override fun position(): Long {
        ensureOpen()
        synchronized(ioLock) {
            if (isAppend) {
                position = onSize()
            }
            return position
        }
    }

    final override fun position(newPosition: Long): SeekableByteChannel {
        ensureOpen()
        if (isAppend) {
            // Ignored.
            return this
        }
        synchronized(ioLock) {
            readBuffer.reposition(position, newPosition)
            position = newPosition
        }
        return this
    }

    @Throws(IOException::class)
    final override fun size(): Long {
        ensureOpen()
        synchronized(ioLock) {
            awaitPendingWritesLocked()
        }
        return onSize()
    }

    @Throws(IOException::class)
    final override fun truncate(size: Long): SeekableByteChannel {
        ensureOpen()
        require(size >= 0)
        synchronized(ioLock) {
            awaitPendingWritesLocked()
            val currentSize = onSize()
            if (size >= currentSize) {
                return this
            }
            onTruncate(size)
            position = position.coerceAtMost(size)
        }
        return this
    }

    @Throws(IOException::class)
    protected abstract fun onTruncate(size: Long)

    @Throws(IOException::class)
    protected abstract fun onSize(): Long

    @Throws(IOException::class)
    final override fun force(metaData: Boolean) {
        ensureOpen()
        synchronized(ioLock) {
            awaitPendingWritesLocked()
            onForce(metaData)
        }
    }

    @Throws(IOException::class)
    protected open fun onForce(metaData: Boolean) {}

    @Throws(ClosedChannelException::class)
    private fun ensureOpen() {
        synchronized(closeLock) {
            if (!isOpen) {
                throw ClosedChannelException()
            }
        }
    }

    final override fun isOpen(): Boolean = synchronized(closeLock) { isOpen }

    @Throws(IOException::class)
    final override fun close() {
        synchronized(closeLock) {
            if (!isOpen) {
                return
            }
            isOpen = false
            synchronized(ioLock) {
                readBuffer.closeSafe()
                // A write error must not be lost on close, or the caller would keep an incomplete file.
                var exception: IOException? = null
                try {
                    awaitPendingWritesLocked()
                } catch (e: IOException) {
                    exception = e
                    pendingWrites.clear()
                    pendingWriteBytes = 0
                }
                try {
                    onClose()
                } catch (e: IOException) {
                    if (exception == null) {
                        exception = e
                    } else {
                        exception.addSuppressed(e)
                    }
                }
                exception?.let { throw it }
            }
        }
    }

    protected fun setClosed() {
        synchronized(closeLock) {
            isOpen = false
        }
    }

    @Throws(IOException::class)
    protected open fun onClose() {}

    /**
     * Reads ahead with up to [maxPendingReads] requests in flight. The window starts at one request and grows only
     * while the file is read sequentially, so random access behaves as with a single read-ahead.
     */
    private inner class ReadBuffer : Closeable {
        private val buffer = ByteBuffer.allocate(BUFFER_SIZE).apply { limit(0) }
        private var bufferedPosition = 0L

        // Requests for consecutive ranges, the first one starting at bufferedPosition.
        private val pendingReads = ArrayDeque<PendingRead>()
        private val pendingReadLock = Any()
        private var pendingReadCount = 1
        // Shrinks to what the server returns for a request, like sshj does.
        private var readRequestSize = maxReadRequestSize
        // Whether the buffer has been filled since the last seek; the window grows only from the second fill.
        private var isReadingSequentially = false

        @Throws(IOException::class)
        fun read(destination: ByteBuffer): Int {
            if (!buffer.hasRemaining()) {
                readIntoBuffer()
                if (!buffer.hasRemaining()) {
                    return -1
                }
            }
            val length = destination.remaining().coerceAtMost(buffer.remaining())
            val bufferLimit = buffer.limit()
            buffer.limit(buffer.position() + length)
            destination.put(buffer)
            buffer.limit(bufferLimit)
            return length
        }

        @Throws(IOException::class)
        private fun readIntoBuffer() {
            val pendingRead = synchronized(pendingReadLock) {
                if (pendingReads.isEmpty()) {
                    sendReadsLocked()
                }
                pendingReads.removeFirst()
            }
            val newBuffer = try {
                if (readTimeoutMillis > 0) {
                    pendingRead.future.get(readTimeoutMillis, TimeUnit.MILLISECONDS)
                } else {
                    pendingRead.future.get()
                }
            } catch (e: CancellationException) {
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: InterruptedException) {
                throw InterruptedIOException().apply { initCause(e) }
            } catch (e: TimeoutException) {
                throw readTimedOut(e)
            } catch (e: ExecutionException) {
                // smbj reports its own timeout this way.
                if (readTimeoutMillis > 0 && e.findCauseByClass<TimeoutException>() != null) {
                    throw readTimedOut(e)
                }
                val exception = e.cause ?: e
                if (exception is IOException) {
                    throw exception
                } else {
                    throw IOException(exception)
                }
            }
            buffer.clear()
            buffer.put(newBuffer)
            buffer.flip()
            if (!buffer.hasRemaining()) {
                cancelPendingReads()
                return
            }
            val length = buffer.remaining()
            bufferedPosition += length
            synchronized(pendingReadLock) {
                if (length < pendingRead.size && pendingReads.isNotEmpty()) {
                    // The server limits the request size, or this is the end of the file. Either way the requests
                    // after this one would leave a gap, so drop them and continue with the size the server returned.
                    readRequestSize = length
                    cancelPendingReadsLocked()
                } else if (isReadingSequentially) {
                    pendingReadCount = (pendingReadCount * 2).coerceAtMost(maxPendingReads)
                }
                isReadingSequentially = true
                sendReadsLocked()
            }
        }

        private fun readTimedOut(cause: Exception): IOException {
            cancelPendingReads()
            try {
                onReadTimeout()
            } catch (e: Exception) {
                e.printStackTrace()
            }
            // Not SocketTimeoutException itself: it is an InterruptedIOException, which file jobs take for the user
            // cancelling and end silently. As the cause it still reads as "the server didn't respond".
            val message = "No response from the server for ${readTimeoutMillis / 1000} s"
            return IOException(message, SocketTimeoutException(message).apply { initCause(cause) })
        }

        private fun sendReadsLocked() {
            var position = pendingReads.lastOrNull()?.let { it.position + it.size } ?: bufferedPosition
            while (pendingReads.size < pendingReadCount) {
                val future = onReadAsync(position, readRequestSize, TIMEOUT_MILLIS)
                pendingReads.addLast(PendingRead(position, readRequestSize, future))
                position += readRequestSize
            }
        }

        fun reposition(oldPosition: Long, newPosition: Long) {
            if (newPosition == oldPosition) {
                return
            }
            val newBufferPosition = buffer.position() + (newPosition - oldPosition)
            if (newBufferPosition in 0..buffer.limit()) {
                buffer.position(newBufferPosition.toInt())
            } else {
                synchronized(pendingReadLock) {
                    cancelPendingReadsLocked()
                    // Start over as for a new file: random access shouldn't read far ahead.
                    pendingReadCount = 1
                    readRequestSize = maxReadRequestSize
                    isReadingSequentially = false
                }
                buffer.limit(0)
                bufferedPosition = newPosition
            }
        }

        override fun close() {
            cancelPendingReads()
        }

        private fun cancelPendingReads() {
            synchronized(pendingReadLock) {
                cancelPendingReadsLocked()
            }
        }

        private fun cancelPendingReadsLocked() {
            for (pendingRead in pendingReads) {
                if (shouldCancelRead) {
                    pendingRead.future.cancel(true)
                    if (joinCancelledRead) {
                        try {
                            pendingRead.future.get()
                        } catch (e: Exception) {
                            // Ignored
                        }
                    }
                }
            }
            pendingReads.clear()
        }
    }

    private class PendingRead(val position: Long, val size: Int, val future: Future<ByteBuffer>)

    companion object {
        private const val BUFFER_SIZE = 1024 * 1024
        private const val TIMEOUT_MILLIS = 15_000L
    }
}
