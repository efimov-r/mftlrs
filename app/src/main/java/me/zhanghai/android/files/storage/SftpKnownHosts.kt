/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.sftp.client.HostKey
import me.zhanghai.android.files.provider.sftp.client.HostKeyStore
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

// Известные ключи серверов SFTP, как known_hosts у OpenSSH: по адресу и порту, общие у серверов с одним адресом.
// Ключ запоминается при первом подключении. Ключ адреса, на который нет сохранённого сервера (проверка в форме, сервер
// удалён), не в счёт — его заменит присланный. Сменился — подключения нет, новый ключ ждёт «Доверять новому ключу» на
// странице сервера (только в памяти: после перезапуска — до следующей попытки). Файл SharedPreferences: «host:port» →
// «тип ключ»
internal object SftpKnownHosts : HostKeyStore {
    private const val LOG_TAG = "SftpKnownHosts"
    private const val PREFERENCES_NAME = "sftp_known_hosts"

    private val preferences: SharedPreferences by lazy {
        application.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    private val _state: MutableStateFlow<SftpKnownHostsState> by lazy {
        MutableStateFlow(SftpKnownHostsState(knownKeys = load()))
    }
    val state: StateFlow<SftpKnownHostsState>
        get() = _state

    fun id(host: String, port: Int): String = "${host.lowercase(Locale.ROOT)}:$port"

    override fun getHostKey(host: String, port: Int): HostKey? {
        val id = id(host, port)
        val hasServer = Settings.STORAGES.valueCompat.any { it is SftpServer && id(it.authority.host, it.authority.port) == id }
        return if (hasServer) _state.value.knownKeys[id] else null
    }

    override fun onNewHostKey(host: String, port: Int, key: HostKey) {
        val id = id(host, port)
        _state.update { it.copy(knownKeys = it.knownKeys + (id to key), newKeys = it.newKeys - id) }
        preferences.edit { putString(id, key.toString()) }
        Log.i(LOG_TAG, "Ключ $id запомнен: ${key.typeName} ${key.fingerprint}")
    }

    override fun onHostKeyChanged(host: String, port: Int, knownKey: HostKey, newKey: HostKey): String {
        val id = id(host, port)
        _state.update { it.copy(newKeys = it.newKeys + (id to newKey)) }
        Log.w(LOG_TAG, "Ключ $id сменился: ${knownKey.fingerprint} -> ${newKey.fingerprint}")
        return application.getString(
            R.string.storage_sftp_host_key_changed, "$host:$port", knownKey.displayText, newKey.displayText,
        )
    }

    // «Доверять новому ключу» на странице сервера
    fun acceptNewHostKey(host: String, port: Int) {
        val newKey = _state.value.newKeys[id(host, port)] ?: return
        onNewHostKey(host, port, newKey)
    }

    // После правки списка хранилищ: ключи адресов без серверов забыть — иначе «Добавить без проверки» на тот же адрес
    // сверяло бы с ключом удалённого сервера и после переустановки сказало бы «ключ изменился». Ключ из проверки в
    // форме сохраняется вместе с сервером: правка списка — уже после сохранения
    fun forgetUnused() {
        val usedIds = Settings.STORAGES.valueCompat.filterIsInstance<SftpServer>()
            .mapTo(HashSet()) { id(it.authority.host, it.authority.port) }
        val unusedIds = _state.value.knownKeys.keys - usedIds
        if (unusedIds.isEmpty()) return

        _state.update { it.copy(knownKeys = it.knownKeys - unusedIds, newKeys = it.newKeys - unusedIds) }
        preferences.edit { unusedIds.forEach { remove(it) } }
        Log.i(LOG_TAG, "Забыты ключи адресов без серверов: $unusedIds")
    }

    private fun load(): Map<String, HostKey> =
        preferences.all.mapNotNull { (id, value) -> (value as? String)?.let { HostKey.parse(it) }?.let { id to it } }
            .toMap()
}

internal data class SftpKnownHostsState(
    val knownKeys: Map<String, HostKey> = emptyMap(),
    val newKeys: Map<String, HostKey> = emptyMap(), // ключ сменился — присланный, ждёт «Доверять новому ключу»
)

// «ED25519 · SHA256:…»
internal val HostKey.displayText: String
    get() = "$typeName · $fingerprint"
