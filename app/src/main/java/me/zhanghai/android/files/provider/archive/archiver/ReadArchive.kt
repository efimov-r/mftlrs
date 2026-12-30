/*
 * Copyright (c) 2023 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.archive.archiver

import android.system.OsConstants
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.time.Instant
import java8.nio.channels.SeekableByteChannel
import java8.nio.charset.StandardCharsets
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.PosixFileMode
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.provider.common.moveToByteString
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException

class ReadArchive : Closeable {
    private val archive = Archive.readNew()

    // Format code (Archive.FORMAT_*), known after the first header.
    val formatCode: Int
        get() = Archive.format(archive)

    // Compression filters from the outermost, without "none".
    val filterNames: List<String>
        get() = (0 until Archive.filterCount(archive))
            .mapNotNull { Archive.filterName(archive, it)?.toString(StandardCharsets.UTF_8) }
            .filter { it != "none" }

    @Throws(ArchiveException::class)
    constructor(inputStream: InputStream, passwords: List<String>) {
        var successful = false
        try {
            Archive.setCharset(archive, StandardCharsets.UTF_8.name().toByteArray())
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readSetCallbackData(archive, null)
            val buffer = ByteBuffer.allocate(DEFAULT_BUFFER_SIZE)
            Archive.readSetReadCallback<Any?>(archive) { _, _ ->
                buffer.clear()
                val bytesRead = try {
                    inputStream.read(buffer.array())
                } catch (e: IOException) {
                    throw e.toArchiveException("InputStream.read")
                }
                if (bytesRead != -1) {
                    buffer.limit(bytesRead)
                    buffer
                } else {
                    null
                }
            }
            Archive.readSetSkipCallback<Any?>(archive) { _, _, request ->
                try {
                    inputStream.skip(request)
                } catch (e: IOException) {
                    throw e.toArchiveException("InputStream.skip")
                }
            }
            for (password in passwords) {
                Archive.readAddPassphrase(archive, password.toByteArray())
            }
            Archive.readOpen1(archive)
            successful = true
        } finally {
            if (!successful) {
                close()
            }
        }
    }

    @Throws(ArchiveException::class)
    constructor(channel: SeekableByteChannel, passwords: List<String>) {
        var successful = false
        try {
            Archive.setCharset(archive, StandardCharsets.UTF_8.name().toByteArray())
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readSetCallbackData(archive, null)
            val buffer = ByteBuffer.allocateDirect(DEFAULT_BUFFER_SIZE)
            Archive.readSetReadCallback<Any?>(archive) { _, _ ->
                buffer.clear()
                val bytesRead = try {
                    channel.read(buffer)
                } catch (e: IOException) {
                    throw e.toArchiveException("SeekableByteChannel.read")
                }
                if (bytesRead != -1) {
                    buffer.flip()
                    buffer
                } else {
                    null
                }
            }
            Archive.readSetSkipCallback<Any?>(archive) { _, _, request ->
                try {
                    channel.position(channel.position() + request)
                } catch (e: IOException) {
                    throw e.toArchiveException("SeekableByteChannel.position")
                }
                request
            }
            Archive.readSetSeekCallback<Any?>(archive) { _, _, offset, whence ->
                val newPosition: Long
                try {
                    newPosition = when (whence) {
                        OsConstants.SEEK_SET -> offset
                        OsConstants.SEEK_CUR -> channel.position() + offset
                        OsConstants.SEEK_END -> channel.size() + offset
                        else -> throw ArchiveException(
                            Archive.ERRNO_FATAL,
                            "Unknown whence $whence"
                        )
                    }
                    channel.position(newPosition)
                } catch (e: IOException) {
                    throw e.toArchiveException("SeekableByteChannel.position")
                }
                newPosition
            }
            for (password in passwords) {
                Archive.readAddPassphrase(archive, password.toByteArray())
            }
            Archive.readOpen1(archive)
            successful = true
        } finally {
            if (!successful) {
                close()
            }
        }
    }

    private fun IOException.toArchiveException(message: String): ArchiveException =
        when (this) {
            is InterruptedIOException -> ArchiveException(OsConstants.EINTR, message, this)
            else -> ArchiveException(Archive.ERRNO_FATAL, message, this)
        }

    @Throws(ArchiveException::class)
    fun readEntry(): RawEntry? {
        val entry = Archive.readNextHeader(archive)
        if (entry == 0L) {
            return null
        }
        val name = getEntryString(ArchiveEntry.pathnameUtf8(entry), ArchiveEntry.pathname(entry))
            ?: throw ArchiveException(
                Archive.ERRNO_FATAL, "pathname == null && pathnameUtf8 == null"
            )
        val isEncrypted = ArchiveEntry.isEncrypted(entry)
        val stat = ArchiveEntry.stat(entry)
        val lastModifiedTime = if (ArchiveEntry.mtimeIsSet(entry)) {
            FileTime.from(
                Instant.ofEpochSecond(stat.stMtim.tvSec, stat.stMtim.tvNsec)
            )
        } else {
            null
        }
        val lastAccessTime = if (ArchiveEntry.atimeIsSet(entry)) {
            FileTime.from(
                Instant.ofEpochSecond(stat.stAtim.tvSec, stat.stAtim.tvNsec)
            )
        } else {
            null
        }
        val creationTime = if (ArchiveEntry.birthtimeIsSet(entry)) {
            FileTime.from(
                Instant.ofEpochSecond(
                    ArchiveEntry.birthtime(entry), ArchiveEntry.birthtimeNsec(entry)
                )
            )
        } else {
            null
        }
        val type = PosixFileType.fromMode(stat.stMode)
        val size = stat.stSize
        // TODO: There's no way to know if UID/GID is unset or root.
        val ownerId = stat.stUid
        val ownerName = getEntryString(ArchiveEntry.unameUtf8(entry), ArchiveEntry.uname(entry))
        val groupId = stat.stGid
        val groupName = getEntryString(ArchiveEntry.gnameUtf8(entry), ArchiveEntry.gname(entry))
        val mode = PosixFileMode.fromInt(stat.stMode)
        val symbolicLinkTarget =
            getEntryString(ArchiveEntry.symlinkUtf8(entry), ArchiveEntry.symlink(entry))
        return RawEntry(
            name, isEncrypted, lastModifiedTime, lastAccessTime, creationTime, type, size, ownerId,
            ownerName, groupId, groupName, mode, symbolicLinkTarget
        )
    }

    // libarchive gives a UTF-8 string only for ASCII and for RAR5. Otherwise it gives bytes: already
    // converted to UTF-8 if the format (7Z) or the entry (a flag in ZIP) says what the encoding is,
    // as they are in the archive if not. Which of the two is unknown here, see ArchiveContent.
    private fun getEntryString(stringUtf8: String?, string: ByteArray?): ByteString? =
        stringUtf8?.toByteString() ?: string?.moveToByteString()

    @Throws(ArchiveException::class)
    fun newDataInputStream(): InputStream = DataInputStream()

    @Throws(ArchiveException::class)
    override fun close() {
        Archive.readFree(archive)
    }

    // An entry as it is read, with strings as bytes.
    class RawEntry(
        val name: ByteString,
        val isEncrypted: Boolean,
        private val lastModifiedTime: FileTime?,
        private val lastAccessTime: FileTime?,
        private val creationTime: FileTime?,
        private val type: PosixFileType,
        val size: Long,
        private val ownerId: Int,
        private val ownerName: ByteString?,
        private val groupId: Int,
        private val groupName: ByteString?,
        private val mode: Set<PosixFileModeBit>,
        private val symbolicLinkTarget: ByteString?
    ) {
        val isDirectory: Boolean
            get() = type == PosixFileType.DIRECTORY

        fun toEntry(name: String, decode: (ByteString) -> String): Entry =
            Entry(
                name, isEncrypted, lastModifiedTime, lastAccessTime, creationTime, type, size,
                PosixUser(ownerId, ownerName?.let { decode(it).toByteString() }),
                PosixGroup(groupId, groupName?.let { decode(it).toByteString() }), mode,
                symbolicLinkTarget?.let { decode(it) }, this.name
            )
    }

    class Entry(
        val name: String,
        val isEncrypted: Boolean,
        val lastModifiedTime: FileTime?,
        val lastAccessTime: FileTime?,
        val creationTime: FileTime?,
        val type: PosixFileType,
        val size: Long,
        val owner: PosixUser?,
        val group: PosixGroup?,
        val mode: Set<PosixFileModeBit>,
        val symbolicLinkTarget: String?,
        val rawName: ByteString? = null // null for a directory that has no entry in the archive
    ) {
        val isDirectory: Boolean
            get() = type == PosixFileType.DIRECTORY

        val isSymbolicLink: Boolean
            get() = type == PosixFileType.SYMBOLIC_LINK
    }

    private inner class DataInputStream : InputStream() {
        private val oneByteBuffer = ByteBuffer.allocateDirect(1)

        @Throws(IOException::class)
        override fun read(): Int {
            read(oneByteBuffer)
            return if (oneByteBuffer.hasRemaining()) oneByteBuffer.get().toUByte().toInt() else -1
        }

        @Throws(IOException::class)
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val buffer = ByteBuffer.wrap(b, off, len)
            read(buffer)
            return if (buffer.hasRemaining()) buffer.remaining() else -1
        }

        @Throws(IOException::class)
        private fun read(buffer: ByteBuffer) {
            buffer.clear()
            Archive.readData(archive, buffer)
            buffer.flip()
        }
    }
}
