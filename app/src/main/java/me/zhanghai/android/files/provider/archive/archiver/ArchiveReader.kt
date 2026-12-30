/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.archive.archiver

import java8.nio.channels.SeekableByteChannel
import java8.nio.charset.StandardCharsets
import java8.nio.file.Path
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.DelegateForceableSeekableByteChannel
import me.zhanghai.android.files.provider.common.DelegateInputStream
import me.zhanghai.android.files.provider.common.DelegateNonForceableSeekableByteChannel
import me.zhanghai.android.files.provider.common.ForceableChannel
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.libarchive.Archive
import java.io.Closeable
import java.io.IOException
import java.io.InputStream

private val log = Logger("Archive")

object ArchiveReader {
    // Every header once, data skipped. Returns the format code and the compression filters.
    @Throws(IOException::class)
    fun readHeaders(
        file: Path,
        passwords: List<String>,
        onEntry: (ReadArchive.RawEntry) -> Unit
    ): Pair<Int, List<String>> {
        val (archive, closeable) = openArchive(file, passwords)
        return closeable.use {
            while (true) {
                onEntry(archive.readEntry() ?: break)
            }
            archive.formatCode to archive.filterNames
        }
    }

    @Throws(IOException::class)
    internal fun readContent(
        file: Path,
        passwords: List<String>,
        rootPath: Path
    ): ArchiveContent {
        val entries = mutableListOf<ReadArchive.RawEntry>()
        val (formatCode, _) = readHeaders(file, passwords) { entries += it }
        val utf8Decoder = StrictDecoder(StandardCharsets.UTF_8)
        val utf8Names = when {
            entries.all { it.name.isAscii() || utf8Decoder.decodeOrNull(it.name) != null } -> null
            formatCode and Archive.FORMAT_BASE_MASK == Archive.FORMAT_ZIP -> readZipUtf8Names(file)
            else -> emptySet()
        }
        return ArchiveContent(rootPath, entries, utf8Names)
    }

    private fun readZipUtf8Names(file: Path): Set<ByteString> =
        try {
            file.newByteChannel().use { readZipUtf8Names(it) }
        } catch (e: Exception) {
            // E.g. no random access to the file: all the names are decoded in the same way.
            log.w(e) { "Метки UTF-8 у имён не прочитаны: ${file.toLogString()}" }
            emptySet()
        }

    // The entry is found by the bytes of its name, as they don't depend on the encoding.
    @Throws(IOException::class)
    fun newInputStream(file: Path, passwords: List<String>, entry: ReadArchive.Entry): InputStream? {
        val (archive, closeable) = openArchive(file, passwords)
        var successful = false
        return try {
            while (true) {
                val currentEntry = archive.readEntry() ?: break
                if (currentEntry.name != entry.rawName) {
                    continue
                }
                successful = true
                break
            }
            if (successful) {
                CloseableInputStream(archive.newDataInputStream(), closeable)
            } else {
                null
            }
        } finally {
            if (!successful) {
                closeable.close()
            }
        }
    }

    @Throws(IOException::class)
    private fun openArchive(
        file: Path,
        passwords: List<String>
    ): Pair<ReadArchive, ArchiveCloseable> {
        val channel = try {
            CacheSizeSeekableByteChannel(file.newByteChannel())
        } catch (e: Exception) {
            log.d(e) { "Канал для ${file.toLogString()} не открыт, архив читается потоком" }
            null
        }
        if (channel != null) {
            var successful = false
            try {
                val archive = ReadArchive(channel, passwords)
                successful = true
                return archive to ArchiveCloseable(archive, channel)
            } finally {
                if (!successful) {
                    channel.close()
                }
            }
        }
        val inputStream = file.newInputStream()
        var successful = false
        try {
            val archive = ReadArchive(inputStream, passwords)
            successful = true
            return archive to ArchiveCloseable(archive, inputStream)
        } finally {
            if (!successful) {
                inputStream.close()
            }
        }
    }

    // size() may be called repeatedly for ZIP and 7Z, so make it cached to improve performance.
    private fun CacheSizeSeekableByteChannel(channel: SeekableByteChannel): SeekableByteChannel =
        if (channel is ForceableChannel) {
            CacheSizeForceableSeekableByteChannel(channel)
        } else {
            CacheSizeNonForceableSeekableByteChannel(channel)
        }

    private class CacheSizeNonForceableSeekableByteChannel(
        channel: SeekableByteChannel
    ) : DelegateNonForceableSeekableByteChannel(channel) {
        private val size: Long by lazy { super.size() }

        override fun size(): Long = size
    }

    private class CacheSizeForceableSeekableByteChannel(
        channel: SeekableByteChannel
    ) : DelegateForceableSeekableByteChannel(channel) {
        private val size: Long by lazy { super.size() }

        override fun size(): Long = size
    }

    private class ArchiveCloseable(
        private val archive: ReadArchive,
        private val closeable: Closeable
    ) : Closeable {
        override fun close() {
            @Suppress("ConvertTryFinallyToUseCall")
            try {
                archive.close()
            } finally {
                closeable.close()
            }
        }
    }

    private class CloseableInputStream(
        inputStream: InputStream,
        private val closeable: Closeable
    ) : DelegateInputStream(inputStream) {
        @Throws(IOException::class)
        override fun close() {
            super.close()

            closeable.close()
        }
    }
}
