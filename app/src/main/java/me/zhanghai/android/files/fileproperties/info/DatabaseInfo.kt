/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.linux.isLinuxPath

private val log = Logger("Properties")

// Раздел «База данных»: заголовок SQLite (100 байт) — размер страницы, кодировка, версия схемы; таблицы и число строк —
// системный SQLite только для чтения и только в памяти устройства. Обработчик ошибок пустой: системный по умолчанию
// удаляет файл, который счёл повреждённым
internal object DatabaseInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val path = file.path
        val header = parseSqliteHeader(path.readHead(SQLITE_HEADER_SIZE))
            ?: return listOf(field(R.string.file_properties_media_format, res(R.string.file_properties_info_not_sqlite)))
        val tables = if (path.isLinuxPath) readTables(path.toFile().path) else null

        return buildList {
            this += field(R.string.file_properties_media_format, plain("SQLite 3"))
            this += field(R.string.file_properties_pdf_page_size, InfoText.Size(header.pageSize))
            when (header.textEncoding) {
                1 -> "UTF-8"
                2 -> "UTF-16 LE"
                3 -> "UTF-16 BE"
                else -> null
            }?.let { this += field(R.string.file_properties_info_encoding, plain(it)) }
            if (header.userVersion != 0L) addNumber(R.string.file_properties_info_schema_version, header.userVersion)
            if (!tables.isNullOrEmpty()) {
                this += field(
                    R.string.file_properties_info_tables,
                    InfoText.Join(
                        tables.map { (name, rows) ->
                            res(R.string.file_properties_permission_mode_words_line_format, name, InfoText.Number(rows))
                        },
                        InfoSeparator.LINES,
                    ),
                )
            }
        }
    }

    // Имя таблицы — число строк; не открылась (нет доступа, WAL без права записи) — null
    private suspend fun readTables(path: String): List<Pair<String, Long>>? {
        val context = currentCoroutineContext()
        val database = try {
            SQLiteDatabase.openDatabase(
                path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                DatabaseErrorHandler {},
            )
        } catch (e: Exception) {
            log.d(e) { "Не открыта база $path" }
            return null
        }
        return try {
            val names = database.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
                    "AND name <> 'android_metadata' ORDER BY name",
                null,
            ).use { cursor -> buildList { while (cursor.moveToNext() && size < MAX_TABLES) add(cursor.getString(0)) } }
            names.map { name ->
                context.ensureActive()
                val quotedName = "\"" + name.replace("\"", "\"\"") + "\""
                val rows = database.rawQuery("SELECT COUNT(*) FROM $quotedName", null)
                    .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
                name to rows
            }
        } catch (e: Exception) {
            log.d(e) { "Не прочитаны таблицы базы $path" }
            null
        } finally {
            database.close()
        }
    }
}

internal data class SqliteHeader(val pageSize: Long, val pageCount: Long, val textEncoding: Int, val userVersion: Long)

// «SQLite format 3\0»; размер страницы — 16–17 (1 — это 65 536), страниц — 28, кодировка — 56, user_version — 60
internal fun parseSqliteHeader(bytes: ByteArray): SqliteHeader? {
    if (bytes.size < SQLITE_HEADER_SIZE || String(bytes, 0, 16, Charsets.ISO_8859_1) != "SQLite format 3\u0000") {
        return null
    }
    fun u16(offset: Int) = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    fun u32(offset: Int) = (u16(offset).toLong() shl 16) or u16(offset + 2).toLong()
    val pageSize = u16(16).let { if (it == 1) 65536L else it.toLong() }
    return SqliteHeader(pageSize, u32(28), u32(56).toInt(), u32(60).toInt().toLong())
}

private const val SQLITE_HEADER_SIZE = 100

private const val MAX_TABLES = 100
