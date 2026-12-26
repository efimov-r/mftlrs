/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.DocumentTreeUri
import me.zhanghai.android.files.file.displayName
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

private val log = Logger("Storage")

// Имена папок через системный выбор (DocumentTree). Имя знает только приложение, которому папка принадлежит: его процесс
// может запускаться долго или не ответить вовсе, поэтому в главном потоке его не ждём — BackgroundNames. Файл
// SharedPreferences: адрес папки → имя; отдельно от Settings.STORAGES — там Parcel, новое поле сбросило бы хранилища
internal object DocumentTreeNames {
    private const val PREFERENCES_NAME = "document_tree_names"

    // Не lazy: файл читает поток Android, начиная отсюда — к первому имени на экране он уже в памяти
    private val preferences: SharedPreferences =
        application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val names = BackgroundNames(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        nowMillis = SystemClock::elapsedRealtime,
        load = { preferences.all.mapNotNull { (uri, name) -> (name as? String)?.let { uri to it } }.toMap() },
        onChange = ::onNameChange,
    )

    private val _changes = MutableLiveData<Map<String, String>>()

    // Имя пришло или сменилось — показать заново всё, где есть Storage.getName; до первой смены значения нет
    val changes: LiveData<Map<String, String>>
        get() = _changes

    // Последнее известное имя, null — ещё не узнали; свежее придёт в changes
    fun get(uri: DocumentTreeUri): String? = names.get(uri.value.toString()) { read(uri) }

    private fun read(uri: DocumentTreeUri): String? {
        val startMillis = SystemClock.elapsedRealtime()
        return uri.displayName.also {
            log.d { "Имя папки ${uri.value}: «$it», за ${SystemClock.elapsedRealtime() - startMillis} мс" }
        }
    }

    private fun onNameChange(uri: String, name: String) {
        preferences.edit { putString(uri, name) }
        _changes.postValue(names.known)
    }

    // После правки списка хранилищ
    fun forgetUnused() {
        val usedUris = Settings.STORAGES.valueCompat.filterIsInstance<DocumentTree>()
            .mapTo(HashSet()) { it.uri.value.toString() }
        val unusedUris = names.retain(usedUris)
        if (unusedUris.isNotEmpty()) preferences.edit { unusedUris.forEach { remove(it) } }
    }
}
