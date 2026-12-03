/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import java8.nio.channels.SeekableByteChannel
import java.nio.ByteBuffer

// Канал над массивом — для читателей, которым нужен произвольный доступ к файлу
class ByteArrayChannel(private val bytes: ByteArray) : SeekableByteChannel {
    private var position = 0L

    override fun read(destination: ByteBuffer): Int {
        if (position >= bytes.size) return -1
        val count = minOf(destination.remaining().toLong(), bytes.size - position).toInt()
        destination.put(bytes, position.toInt(), count)
        position += count
        return count
    }

    override fun write(source: ByteBuffer): Int = throw UnsupportedOperationException()

    override fun position(): Long = position

    override fun position(newPosition: Long): SeekableByteChannel {
        position = newPosition
        return this
    }

    override fun size(): Long = bytes.size.toLong()

    override fun truncate(size: Long): SeekableByteChannel = throw UnsupportedOperationException()

    override fun isOpen(): Boolean = true

    override fun close() {}
}
