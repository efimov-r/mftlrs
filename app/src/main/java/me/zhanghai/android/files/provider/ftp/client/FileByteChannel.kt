/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.ftp.client

import me.zhanghai.android.files.compat.nullInputStream
import me.zhanghai.android.files.provider.common.AbstractFileByteChannel
import me.zhanghai.android.files.provider.common.WriteTimeoutOutputStream
import me.zhanghai.android.files.provider.common.readFully
import org.apache.commons.net.ftp.FTPClient
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

class FileByteChannel(
    private val client: FTPClient,
    private val releaseClient: (FTPClient) -> Unit,
    private val path: String,
    isAppend: Boolean
) : AbstractFileByteChannel(isAppend, joinCancelledRead = true, maxReadRequestSize = MAX_READ_SIZE) {
    private val clientLock = Any()

    @Throws(IOException::class)
    override fun onRead(position: Long, size: Int): ByteBuffer {
        val destination = ByteBuffer.allocate(size)
        synchronized(clientLock) {
            client.cutOffOnTimeout {
                client.restartOffset = position
                val inputStream = client.retrieveFileStream(path)
                    ?: client.throwNegativeReplyCodeException()
                var isCompleted = false
                try {
                    val limit = inputStream.use {
                        it.readFully(destination.array(), destination.arrayOffset(), size)
                    }
                    destination.limit(limit)
                } finally {
                    // We will likely close the input stream before the file is fully
                    // read and it will result in a false return value here, but that's
                    // totally fine. A cut-off client has no control connection left.
                    if (!client.isCutOff) {
                        isCompleted = client.completePendingCommand()
                    }
                }
                // Nothing at all is the end of the file for the reader, but a lost data connection looks the same. If
                // it is lost later, the next request goes on from there.
                if (!destination.hasRemaining() && !isCompleted) {
                    val exception = client.createReadException()
                    if (position < onSize()) {
                        throw exception
                    }
                }
            }
        }
        return destination
    }

    @Throws(IOException::class)
    override fun onWrite(position: Long, source: ByteBuffer) {
        synchronized(clientLock) {
            client.cutOffOnTimeout {
                client.restartOffset = position
                store(source, client.storeFileStream(path))
            }
        }
    }

    @Throws(IOException::class)
    override fun onAppend(source: ByteBuffer) {
        synchronized(clientLock) {
            client.cutOffOnTimeout { store(source, client.appendFileStream(path)) }
        }
    }

    // Through a stream of our own rather than storeFile(): a write to a dead connection must fail in time.
    @Throws(IOException::class)
    private fun store(source: ByteBuffer, outputStream: OutputStream?) {
        outputStream ?: client.throwNegativeReplyCodeException()
        WriteTimeoutOutputStream(outputStream, TIMEOUT_MILLIS.toLong()) { client.cutOff() }.use {
            // I don't think we are using native or read-only ByteBuffer, so just call array() here.
            it.write(source.array(), source.arrayOffset() + source.position(), source.remaining())
        }
        source.position(source.limit())
        if (!client.completePendingCommand()) {
            client.throwNegativeReplyCodeException()
        }
    }

    @Throws(IOException::class)
    override fun onTruncate(size: Long) {
        synchronized(clientLock) {
            client.cutOffOnTimeout {
                client.restartOffset = size
                InputStream::class.nullInputStream().use {
                    if (!client.storeFile(path, it)) {
                        client.throwNegativeReplyCodeException()
                    }
                }
            }
        }
    }

    @Throws(IOException::class)
    override fun onSize(): Long {
        val sizeString = synchronized(clientLock) {
            client.cutOffOnTimeout { client.getSize(path) ?: client.throwNegativeReplyCodeException() }
        }
        return sizeString.toLongOrNull() ?: throw IOException("Invalid size $sizeString")
    }

    @Throws(IOException::class)
    override fun onClose() {
        synchronized(clientLock) { releaseClient(client) }
    }

    companion object {
        // Smaller than the default 1 MiB: a request for an archive entry shouldn't read much more than needed on a
        // slow link.
        private const val MAX_READ_SIZE = 256 * 1024
    }
}
