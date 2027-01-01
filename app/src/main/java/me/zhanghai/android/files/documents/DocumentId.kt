/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.documents

import java8.nio.file.InvalidPathException
import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.asByteStringListPath
import me.zhanghai.android.files.provider.common.getPath
import me.zhanghai.android.files.provider.common.moveToByteString
import me.zhanghai.android.files.provider.common.toByteString

// Адрес файла для других приложений: id хранилища и путь на нём — «-123:/DCIM/Camera/a.jpg». Без адреса сервера и
// логина: приложение их не видит, а доступ переживает смену адреса и пароля. Приложения хранят адреса годами — формат не
// менять. Имя не в UTF-8 строкой не передать — путь байтами: «-123#2f61»
internal class DocumentId(val storageId: Long, private val path: ByteString) {
    // Путь в хранилище с корнем rootPath; null — он не там или обходной («..»)
    fun pathIn(rootPath: Path): Path? {
        val file = try {
            rootPath.fileSystem.getPath(path)
        } catch (e: InvalidPathException) {
            return null
        }
        if (!file.isAbsolute || !file.startsWith(rootPath)) return null
        val names = (rootPath.nameCount..<file.nameCount).map { file.getNameByteString(it).toString() }
        return file.takeIf { names.none { it == "." || it == ".." } }
    }

    override fun toString(): String {
        val text = path.toString()
        val isUtf8 = text.toByteArray().contentEquals(path.borrowBytes())
        return if (isUtf8) "$storageId$TEXT_MARK$text" else "$storageId$BYTES_MARK${path.borrowBytes().toHexString()}"
    }

    companion object {
        private const val TEXT_MARK = ':'
        private const val BYTES_MARK = '#'

        fun of(storageId: Long, path: Path): DocumentId =
            DocumentId(storageId, path.asByteStringListPath().toByteString())

        // null — не наш адрес
        fun parse(documentId: String): DocumentId? {
            val markIndex = documentId.indexOfAny(charArrayOf(TEXT_MARK, BYTES_MARK))
            if (markIndex == -1) return null
            val storageId = documentId.substring(0, markIndex).toLongOrNull() ?: return null
            val text = documentId.substring(markIndex + 1)
            val path = if (documentId[markIndex] == TEXT_MARK) {
                text.toByteString()
            } else {
                try {
                    text.hexToByteArray().moveToByteString()
                } catch (e: IllegalArgumentException) {
                    return null
                }
            }
            return DocumentId(storageId, path)
        }
    }
}
