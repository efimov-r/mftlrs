/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import androidx.core.app.LocaleManagerCompat
import androidx.core.content.edit
import java8.nio.file.Path
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.archiver.charsetOrNull
import me.zhanghai.android.files.provider.archive.archiver.isForFileNames
import me.zhanghai.android.files.util.toList
import me.zhanghai.android.files.util.valueCompat
import java.nio.charset.Charset
import java.util.Locale

private val log = Logger("Archive")

// Кодировка имён для архивов, в которых она не указана: выбранная для этого архива («Кодировка имён…» в его меню), нет —
// из настроек. AUTO — подобрать по языкам телефона (autoArchiveCharset). Читать можно в любом потоке. Файл
// SharedPreferences: адрес архива → кодировка; адрес, а не путь — у архивов на разных серверах пути могут совпасть
internal object ArchiveNameEncodings {
    const val AUTO = "auto"

    private const val PREFERENCES_NAME = "archive_name_encodings"

    private val preferences by lazy { application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }

    // Сменили выбор для какого-нибудь архива
    private val _choiceChanges =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val choiceChanges: SharedFlow<Unit>
        get() = _choiceChanges

    // Язык mftlrs, потом список из настроек Android
    val languages: List<Locale>
        get() = LocaleManagerCompat.getApplicationLocales(application).toList() +
            LocaleManagerCompat.getSystemLocales(application).toList()

    // null — для этого архива не выбрана
    fun getChoice(archiveFile: Path): String? = preferences.getString(key(archiveFile), null)

    // null — забыть выбор
    fun setChoice(archiveFile: Path, encoding: String?) {
        log.i { "Кодировка имён ${encoding ?: "по умолчанию"}: ${archiveFile.toLogString()}" }
        preferences.edit { putString(key(archiveFile), encoding) }
        _choiceChanges.tryEmit(Unit)
    }

    fun getEncoding(archiveFile: Path): String =
        getChoice(archiveFile) ?: Settings.ARCHIVE_FILE_NAME_ENCODING.valueCompat

    // null — AUTO или кодировка, которой в телефоне нет или в которой не бывает имён файлов
    fun getCharset(encoding: String): Charset? =
        if (encoding == AUTO) null else charsetOrNull(encoding)?.takeIf { it.isForFileNames() }

    // Что на самом деле действует: вместо кодировки, которая не подходит, — AUTO
    fun getEffectiveEncoding(encoding: String): String = if (getCharset(encoding) != null) encoding else AUTO

    private fun key(archiveFile: Path): String = archiveFile.toUri().toString()
}
