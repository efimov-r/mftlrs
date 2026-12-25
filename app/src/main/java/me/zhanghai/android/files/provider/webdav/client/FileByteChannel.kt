/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.webdav.client

import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.exception.DavException
import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.property.webdav.GetContentLength
import me.zhanghai.android.files.provider.common.AbstractFileByteChannel
import me.zhanghai.android.files.provider.common.EMPTY
import me.zhanghai.android.files.provider.common.readFully
import me.zhanghai.android.files.provider.webdav.toFileSystemException
import me.zhanghai.android.files.provider.webdav.toFileSystemExceptionForCreate
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer

// DavException isn't an IOException, which is what users of a channel expect, so it never leaves this class.
// https://blog.sphere.chronosempire.org.uk/2012/11/21/webdav-and-the-http-patch-nightmare
class FileByteChannel(
    private val resource: DavResource,
    private val file: String,
    private val patchSupport: PatchSupport,
    isAppend: Boolean
) : AbstractFileByteChannel(isAppend, maxReadRequestSize = MAX_READ_SIZE) {
    private var nextSequentialWritePosition = 0L
    private var sequentialWriteOutputStream: OutputStream? = null

    @Throws(IOException::class)
    override fun onRead(position: Long, size: Int): ByteBuffer {
        val inputStream = try {
            resource.getRangeCompat("*/*", position, size, null)
        } catch (e: DavException) {
            if (e is HttpException && e.code == HTTP_RANGE_NOT_SATISFIABLE) {
                // We were reading at/past end of file
                return ByteBuffer::class.EMPTY
            }
            throw e.toFileSystemException(file)
        }
        val destination = ByteBuffer.allocate(size)
        val limit = inputStream.use {
            it.readFully(destination.array(), destination.arrayOffset(), size)
        }
        destination.limit(limit)
        return destination
    }

    @Throws(IOException::class)
    override fun onWrite(position: Long, source: ByteBuffer) {
        try {
            write(position, source)
        } catch (e: DavException) {
            throw e.toFileSystemExceptionForCreate(file)
        }
    }

    @Throws(DavException::class, IOException::class)
    private fun write(position: Long, source: ByteBuffer) {
        when (patchSupport) {
            PatchSupport.APACHE ->
                resource.putRangeCompat(source, position) {}
            PatchSupport.SABRE ->
                resource.patchCompat(source, position) {}
            PatchSupport.NONE -> {
                if (position != nextSequentialWritePosition) {
                    throw IOException("Unsupported non-sequential write")
                }
                val outputStream = sequentialWriteOutputStream
                    ?: resource.putCompat().also { sequentialWriteOutputStream = it }
                val remaining = source.remaining()
                // I don't think we are using native or read-only ByteBuffer, so just call array()
                // here.
                outputStream.write(
                    source.array(), source.arrayOffset() + source.position(), remaining
                )
                nextSequentialWritePosition += remaining
            }
        }
    }

    @Throws(IOException::class)
    override fun onTruncate(size: Long) {
        if (size == 0L) {
            try {
                resource.put(byteArrayOf().toRequestBody()) {}
            } catch (e: DavException) {
                throw e.toFileSystemExceptionForCreate(file)
            }
        } else {
            throw IOException("Unsupported truncate to non-zero size")
        }
    }

    @Throws(IOException::class)
    override fun onSize(): Long {
        val response = try {
            Client.findProperties(resource, GetContentLength.NAME)
        } catch (e: DavException) {
            throw e.toFileSystemException(file)
        }
        val getContentLength = response[GetContentLength::class.java]
            ?: throw IOException("Missing GetContentLength")
        return getContentLength.contentLength ?: throw IOException("Invalid GetContentLength")
    }

    @Throws(IOException::class)
    override fun onClose() {
        try {
            sequentialWriteOutputStream?.close()
        } catch (e: DavException) {
            throw e.toFileSystemExceptionForCreate(file)
        }
    }

    companion object {
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416

        // Smaller than the default 1 MiB: a request for an archive entry shouldn't read much more than needed on a
        // slow link.
        private const val MAX_READ_SIZE = 256 * 1024
    }
}
