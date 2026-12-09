/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import java.io.IOException
import java.security.PublicKey
import net.schmizz.sshj.transport.verification.HostKeyVerifier

// Известные ключи хостов SSH — задаёт приложение (storage/SftpKnownHosts), как Authenticator
interface HostKeyStore {
    // Известный ключ хоста; null — не знаем: первый присланный запоминается
    fun getHostKey(host: String, port: Int): HostKey?

    fun onNewHostKey(host: String, port: Int, key: HostKey)

    // Ключ сменился, подключения не будет. Возвращает текст ошибки для человека
    fun onHostKeyChanged(host: String, port: Int, knownKey: HostKey, newKey: HostKey): String
}

// Ключ хоста SSH не совпал с известным. message — для лога, userMessage — для человека
class HostKeyChangedException(
    val host: String,
    val port: Int,
    val knownKey: HostKey,
    val newKey: HostKey,
    val userMessage: String,
) : IOException("Host key of $host:$port changed: ${knownKey.fingerprint} -> ${newKey.fingerprint}")

private const val MAX_CAUSES = 16 // цепочка с циклом не повесит

// Текст о смене ключа хоста для человека, если она есть в цепочке причин (провайдер заворачивает её в
// FileSystemException); иначе null
fun Throwable.hostKeyChangedMessage(): String? =
    generateSequence(this) { it.cause }.take(MAX_CAUSES).firstNotNullOfOrNull {
        (it as? HostKeyChangedException)?.userMessage
    }

// Проверка ключа хоста по HostKeyStore, на одно соединение: ключа нет — запомнить, совпал — пустить, сменился —
// отказать и оставить исключение с подробностями (sshj бросит своё, без них)
internal class StoreHostKeyVerifier(private val store: HostKeyStore) : HostKeyVerifier {
    var changedException: HostKeyChangedException? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val newKey = HostKey.of(key)
        val knownKey = store.getHostKey(hostname, port)
        return when (knownKey) {
            null -> {
                store.onNewHostKey(hostname, port, newKey)
                true
            }
            newKey -> true
            else -> {
                val userMessage = store.onHostKeyChanged(hostname, port, knownKey, newKey)
                changedException = HostKeyChangedException(hostname, port, knownKey, newKey, userMessage)
                false
            }
        }
    }

    // Для известного хоста — ключ того же типа: смена порядка алгоритмов в sshj не выглядит сменой ключа
    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> =
        store.getHostKey(hostname, port)?.type?.let { SshAlgorithms.hostKeyAlgorithmsOf(it) } ?: emptyList()
}
