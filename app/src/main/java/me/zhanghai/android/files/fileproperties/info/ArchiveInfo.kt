/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.archiver.ArchiveReader
import me.zhanghai.android.libarchive.Archive
import kotlin.math.max

private val log = Logger("Properties")

// Раздел «Архив»: libarchive читает все заголовки (данные пропускает) — формат и сжатие, папки и файлы, размер после
// распаковки, шифрование; у комиксов — страницы-картинки; у ZIP — комментарий из конца файла. tar.gz и tar.xz
// распаковываются целиком — долго, поэтому раздел читается при раскрытии и отменяется при сворачивании
internal object ArchiveInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val context = currentCoroutineContext()
        val path = file.path
        val isComic = file.extension.lowercase().substringAfterLast('.') in COMIC_EXTENSIONS
        val directories = ArchiveDirectories()
        var files = 0
        var uncompressedSize = 0L
        var encryptedFiles = 0
        var images = 0
        val headers = try {
            ArchiveReader.readHeaders(path, emptyList()) { entry ->
                context.ensureActive()
                if (entry.isDirectory) {
                    directories.addDirectory(entry.name)
                } else {
                    directories.addFile(entry.name)
                    files++
                    uncompressedSize += max(entry.size, 0)
                    if (entry.isEncrypted) encryptedFiles++
                    if (isComic && isImageName(entry.name)) images++
                }
            }
        } catch (e: Exception) {
            // Имена файлов тоже зашифрованы (7z, RAR5 с паролем на заголовки): без пароля дальше не прочитать
            if (!e.isEncryptionError()) throw e
            null
        }

        return buildList {
            if (headers == null) {
                this += field(R.string.file_properties_info_encryption, res(R.string.file_properties_info_encryption_headers))
                return@buildList
            }
            val (formatCode, filters) = headers
            archiveFormatName(formatCode, filters)?.let { this += field(R.string.file_properties_media_format, plain(it)) }
            this += field(R.string.file_properties_basic_contents, contentsText(directories.count, files))
            if (uncompressedSize > 0) {
                val ratio = (file.attributes.size() * 100 / uncompressedSize).toInt()
                this += field(
                    R.string.file_properties_info_uncompressed_size,
                    if (ratio in 1..99) {
                        res(R.string.file_properties_info_uncompressed_ratio_format, InfoText.Size(uncompressedSize), ratio)
                    } else {
                        InfoText.Size(uncompressedSize)
                    },
                )
            }
            when {
                encryptedFiles > 0 && encryptedFiles == files ->
                    this += field(R.string.file_properties_info_encryption, res(R.string.file_properties_info_encryption_all))
                encryptedFiles > 0 ->
                    this += field(R.string.file_properties_info_encryption, res(R.string.file_properties_info_encryption_some))
            }
            if (isComic) addNumber(R.string.file_properties_info_pages, images.toLong())
            if (formatCode and Archive.FORMAT_BASE_MASK == Archive.FORMAT_ZIP) {
                val comment = try {
                    path.useChannel { channel ->
                        val size = channel.size()
                        val tailSize = minOf(size, ZIP_TAIL_SIZE.toLong()).toInt()
                        zipComment(channel.readAt(size - tailSize, tailSize))
                    }
                } catch (e: Exception) {
                    log.d(e) { "Не прочитан комментарий ZIP ${path.toLogString()}" }
                    null
                }
                addText(R.string.file_properties_info_comment, comment)
            }
        }
    }

    private fun Throwable.isEncryptionError(): Boolean {
        val message = message.orEmpty().lowercase()
        return "passphrase" in message || "encrypt" in message || cause?.isEncryptionError() == true
    }
}

// Папки архива: свои записи и родительские папки файлов — ZIP часто не пишет записей для папок. Путь без «./» и
// «/» по краям; у каждой добавленной папки уже есть все родительские, поэтому обход вверх останавливается на первой
// известной
internal class ArchiveDirectories {
    private val paths = mutableSetOf<String>()

    val count: Int
        get() = paths.size

    fun addDirectory(name: String) {
        var path = normalize(name)
        while (path.isNotEmpty() && path != "." && paths.add(path)) path = path.substringBeforeLast('/', "")
    }

    fun addFile(name: String) {
        addDirectory(normalize(name).substringBeforeLast('/', ""))
    }

    private fun normalize(name: String): String = name.removePrefix("./").trim('/')
}

// «3 папки, 12 файлов»; пустой — «Пусто»
internal fun contentsText(directories: Int, files: Int): InfoText {
    if (directories == 0 && files == 0) return res(R.string.empty)
    val parts = buildList {
        if (directories > 0) add(plural(R.plurals.file_list_subtitle_directory_count_format, directories))
        if (files > 0) add(plural(R.plurals.file_list_subtitle_file_count_format, files))
    }
    return InfoText.Join(parts, InfoSeparator.COMMA)
}

// Короткое имя формата и фильтры сжатия: «TAR · XZ»; у одиночного сжатого файла — только фильтр («GZIP»)
internal fun archiveFormatName(formatCode: Int, filters: List<String>): String? {
    val name = when (formatCode and Archive.FORMAT_BASE_MASK) {
        Archive.FORMAT_ZIP -> "ZIP"
        Archive.FORMAT_7ZIP -> "7z"
        Archive.FORMAT_RAR -> "RAR"
        Archive.FORMAT_RAR_V5 -> "RAR5"
        Archive.FORMAT_TAR -> "TAR"
        Archive.FORMAT_ISO9660 -> "ISO 9660"
        Archive.FORMAT_CPIO -> "CPIO"
        Archive.FORMAT_AR -> "AR"
        Archive.FORMAT_XAR -> "XAR"
        Archive.FORMAT_LHA -> "LHA"
        Archive.FORMAT_CAB -> "CAB"
        Archive.FORMAT_WARC -> "WARC"
        else -> null
    }
    return (listOfNotNull(name) + filters.map { it.uppercase() }).joinToString(" · ").ifEmpty { null }
}

// Комментарий ZIP: запись конца центрального каталога (PK\5\6) с конца, длина комментария — по смещению 20
internal fun zipComment(tail: ByteArray): String? {
    for (offset in tail.size - EOCD_SIZE downTo 0) {
        if (tail[offset] != 0x50.toByte() || tail[offset + 1] != 0x4B.toByte() ||
            tail[offset + 2] != 0x05.toByte() || tail[offset + 3] != 0x06.toByte()
        ) {
            continue
        }
        val length = (tail[offset + 20].toInt() and 0xFF) or ((tail[offset + 21].toInt() and 0xFF) shl 8)
        if (offset + EOCD_SIZE + length > tail.size) continue
        return String(tail, offset + EOCD_SIZE, length, Charsets.UTF_8).trim().ifEmpty { null }
    }
    return null
}

internal fun isImageName(name: String): Boolean = name.substringAfterLast('.').lowercase() in IMAGE_EXTENSIONS

private const val EOCD_SIZE = 22

private const val ZIP_TAIL_SIZE = 65535 + EOCD_SIZE

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "avif", "heic", "jxl")
