/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import java.io.IOException
import java.nio.ByteBuffer
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.ftp.isFtpPath
import me.zhanghai.android.files.provider.linux.isLinuxPath

val Path.isMediaMetadataRetrieverCompatible: Boolean
    get() = !isFtpPath

fun MediaMetadataRetriever.setDataSource(path: Path) {
    when {
        path.isLinuxPath -> setDataSource(path.toFile().path)
        path.isDocumentPath ->
            DocumentResolver.openParcelFileDescriptor(path as DocumentResolver.Path, "r")
                .use { pfd -> setDataSource(pfd.fileDescriptor) }
        else -> {
            val dataSource = newPathMediaDataSource(path)
            try {
                setDataSource(dataSource)
            } catch (e: RuntimeException) {
                // The framework doesn't tell a failed read (e.g. a lost connection) from a damaged file.
                throw dataSource.exception?.apply { addSuppressed(e) } ?: e
            }
        }
    }
}

// Same sources as for MediaMetadataRetriever: the extractor reads tracks that the retriever doesn't expose.
fun MediaExtractor.setDataSource(path: Path) {
    when {
        path.isLinuxPath -> setDataSource(path.toFile().path)
        path.isDocumentPath ->
            DocumentResolver.openParcelFileDescriptor(path as DocumentResolver.Path, "r")
                .use { pfd -> setDataSource(pfd.fileDescriptor) }
        else -> setDataSource(newPathMediaDataSource(path))
    }
}

private fun newPathMediaDataSource(path: Path): PathMediaDataSource {
    val channel = try {
        path.newByteChannel()
    } catch (e: IOException) {
        throw IllegalArgumentException(e)
    }
    return PathMediaDataSource(channel)
}

private class PathMediaDataSource(private val channel: SeekableByteChannel) : MediaDataSource() {
    // Read by the media service on a binder thread.
    @Volatile
    var exception: IOException? = null
        private set

    @Throws(IOException::class)
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
        try {
            channel.position(position)
            channel.read(ByteBuffer.wrap(buffer, offset, size))
        } catch (e: IOException) {
            exception = e
            throw e
        }

    @Throws(IOException::class)
    override fun getSize(): Long {
        return channel.size()
    }

    @Throws(IOException::class)
    override fun close() {
        channel.close()
    }
}
