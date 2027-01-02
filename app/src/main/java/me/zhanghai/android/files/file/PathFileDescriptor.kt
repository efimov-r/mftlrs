/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2027.
 */

package me.zhanghai.android.files.file

import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StrictMode
import android.system.ErrnoException
import android.system.OsConstants
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.FileSystemLoopException
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.StandardOpenOption
import me.zhanghai.android.files.app.storageManager
import me.zhanghai.android.files.compat.ProxyFileDescriptorCallbackCompat
import me.zhanghai.android.files.compat.openProxyFileDescriptorCompat
import me.zhanghai.android.files.filejob.UploadCopies
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.IsDirectoryException
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.util.hasBits
import me.zhanghai.android.files.util.withoutPenaltyDeathOnNetwork
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.channels.ClosedByInterruptException

private val log = Logger("Files")

/**
 * Open the file for another app, [mode] is that of [ParcelFileDescriptor]. A local file is opened
 * directly; any other is read by us as the app asks for it, on its own thread: a server that stopped
 * responding shouldn't stop the other open files. To write such a file (on a server, in a folder that
 * needs root or Shizuku), the app gets a copy, see [UploadCopies]. Opening for writing may download the
 * file first, [signal] stops that with an [android.os.OperationCanceledException].
 */
@Throws(IOException::class)
internal fun Path.openFileDescriptor(mode: Int, signal: CancellationSignal? = null): ParcelFileDescriptor {
    if (!mode.hasBits(ParcelFileDescriptor.MODE_WRITE_ONLY)) {
        UploadCopies.openForReading(this)?.let { return it }
        return if (canOpenDirectly(mode)) ParcelFileDescriptor.open(toFile(), mode) else openProxyForReading()
    }
    val writeMode = mode.withTruncation()
    if (canOpenDirectly(writeMode)) {
        val file = toFile()
        // Otherwise the gallery may keep the old thumbnail and size, as the system provider does it too.
        return ParcelFileDescriptor.open(file, writeMode, Handler(Looper.getMainLooper())) { MediaScanner.scan(file) }
    }
    if (fileSystem.isReadOnly) {
        throw AccessDeniedException(toString())
    }
    return StrictMode::class.withoutPenaltyDeathOnNetwork { UploadCopies.openForWriting(this, writeMode, signal) }
}

/**
 * "w" without "t" replaces the file as well, like in FileProvider of AndroidX: otherwise the end of a longer
 * old file would stay after the new content.
 */
internal fun Int.withTruncation(): Int {
    val isOnlyOverwriting = this and ParcelFileDescriptor.MODE_READ_WRITE == ParcelFileDescriptor.MODE_WRITE_ONLY
        && !hasBits(ParcelFileDescriptor.MODE_APPEND)
    return if (isOnlyOverwriting) this or ParcelFileDescriptor.MODE_TRUNCATE else this
}

@Throws(IOException::class)
private fun Path.openProxyForReading(): ParcelFileDescriptor {
    // Strict mode thread policy is passed through binder, but some apps (notably music players)
    // like to open file on their main thread.
    val channel = StrictMode::class.withoutPenaltyDeathOnNetwork { newByteChannel(StandardOpenOption.READ) }
    val thread = HandlerThread("mftlrs-file").apply { start() }
    return try {
        storageManager.openProxyFileDescriptorCompat(
            ParcelFileDescriptor.MODE_READ_ONLY, ChannelCallback(channel, thread), Handler(thread.looper)
        )
    } catch (e: IOException) {
        thread.quitSafely()
        try {
            channel.close()
        } catch (closeException: IOException) {
            e.addSuppressed(closeException)
        }
        throw e
    }
}

private fun Path.canOpenDirectly(mode: Int): Boolean {
    if (!isLinuxPath) {
        return false
    }
    val file = toFile()
    if (file.isDirectory) {
        return false
    }
    if (!file.exists()) {
        // Deleted while the app had it open: saving creates it again.
        return mode.hasBits(ParcelFileDescriptor.MODE_CREATE) && file.parentFile?.canWrite() == true
    }
    // MODE_READ_WRITE has both bits.
    val needRead = mode.hasBits(ParcelFileDescriptor.MODE_READ_ONLY)
    val needWrite = mode.hasBits(ParcelFileDescriptor.MODE_WRITE_ONLY)
    return !((needRead && !file.canRead()) || (needWrite && !file.canWrite()))
}

private class ChannelCallback(
    private val channel: SeekableByteChannel,
    private val thread: HandlerThread
) : ProxyFileDescriptorCallbackCompat() {
    private var offset = 0L
    private var released = false
    private var hasFailed = false

    @Throws(ErrnoException::class)
    override fun onGetSize(): Long {
        ensureNotReleased()
        return try {
            channel.size()
        } catch (e: IOException) {
            throw e.toErrnoException()
        }
    }

    @Throws(ErrnoException::class)
    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
        ensureNotReleased()
        if (this.offset != offset) {
            try {
                channel.position(offset)
            } catch (e: IOException) {
                throw e.toErrnoException()
            }
            this.offset = offset
        }
        val buffer = ByteBuffer.wrap(data, 0, size)
        // Unlike ReadableByteChannel which may not fill the buffer and returns -1 upon
        // end-of-stream, we need to read as much as we can unless end-of-stream is reached.
        while (buffer.hasRemaining()) {
            val channelSize = try {
                channel.read(buffer)
            } catch (e: IOException) {
                throw e.toErrnoException()
            }
            if (channelSize == -1) {
                break
            }
            this.offset += channelSize
        }
        return (this.offset - offset).toInt()
    }

    @Throws(ErrnoException::class)
    override fun onFsync() {
        ensureNotReleased()
    }

    @Throws(ErrnoException::class)
    private fun ensureNotReleased() {
        if (released) {
            throw ErrnoException(null, OsConstants.EBADF)
        }
    }

    override fun onRelease() {
        if (released) {
            return
        }
        released = true
        try {
            channel.close()
        } catch (e: IOException) {
            log.d(e) { "Канал файла не закрыт" }
        } finally {
            thread.quitSafely()
        }
    }

    private fun IOException.toErrnoException(): ErrnoException {
        if (!hasFailed) { // the app may ask again and again
            hasFailed = true
            log.w(this) { "Ошибка в файле, открытом другим приложением" }
        }
        val cause = cause
        return if (this is FileSystemException && cause is SyscallException) {
            ErrnoException(cause.functionName, cause.errno, this)
        } else {
            val errno = when (this) {
                is AccessDeniedException -> OsConstants.EPERM
                is FileSystemLoopException -> OsConstants.ELOOP
                is InvalidFileNameException -> OsConstants.EINVAL
                is IsDirectoryException -> OsConstants.EISDIR
                is NoSuchFileException -> OsConstants.ENOENT
                is ClosedByInterruptException, is InterruptedIOException -> OsConstants.EINTR
                else -> OsConstants.EIO
            }
            ErrnoException(message, errno, this)
        }
    }
}
