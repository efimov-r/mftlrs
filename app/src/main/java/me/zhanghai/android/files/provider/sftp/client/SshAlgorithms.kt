/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import java.io.IOException
import net.schmizz.sshj.Config
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.transport.TransportException

// Алгоритмы SSH как у клиента OpenSSH 10.5 по умолчанию: без CBC, 3DES, RC4, Blowfish, MD5, обмена ключами на SHA-1
// и подписи ключа хоста SHA-1 (ssh-rsa) и DSA. sshj по умолчанию разрешает их все
internal object SshAlgorithms {
    // Порядок — предпочтение: в SSH берётся первый алгоритм клиента, который знает сервер
    val CIPHERS = listOf(
        "chacha20-poly1305@openssh.com",
        "aes128-gcm@openssh.com",
        "aes256-gcm@openssh.com",
        "aes128-ctr",
        "aes192-ctr",
        "aes256-ctr",
    )

    val MACS = listOf(
        "hmac-sha2-256-etm@openssh.com",
        "hmac-sha2-512-etm@openssh.com",
        "hmac-sha1-etm@openssh.com",
        "hmac-sha2-256",
        "hmac-sha2-512",
        "hmac-sha1", // как у OpenSSH: HMAC-SHA1 не взломан, а без него не подключиться к старым серверам
    )

    val WEAK_KEY_EXCHANGES = setOf(
        "diffie-hellman-group1-sha1",
        "diffie-hellman-group14-sha1",
        "diffie-hellman-group-exchange-sha1",
    )

    val WEAK_KEY_ALGORITHMS = setOf(
        "ssh-rsa",
        "ssh-rsa-cert-v01@openssh.com",
        "ssh-dss",
        "ssh-dss-cert-v01@openssh.com",
    )

    fun createConfig(): Config =
        DefaultConfig().apply {
            setCipherFactories(cipherFactories.inOrderOf(CIPHERS))
            setMACFactories(getMACFactories().inOrderOf(MACS))
            setKeyExchangeFactories(keyExchangeFactories.filterNot { it.name in WEAK_KEY_EXCHANGES })
            setKeyAlgorithms(keyAlgorithms.filterNot { it.name in WEAK_KEY_ALGORITHMS })
        }

    // Алгоритмы подписи для известного ключа хоста: RSA-ключ — с подписью SHA-2, а не ssh-rsa (SHA-1), иначе сервер
    // предъявит другой свой ключ и это выглядело бы сменой ключа
    fun hostKeyAlgorithmsOf(keyType: String): List<String> =
        if (keyType == "ssh-rsa") listOf("rsa-sha2-512", "rsa-sha2-256") else listOf(keyType)

    private fun <T> List<Factory.Named<T>>.inOrderOf(names: List<String>): List<Factory.Named<T>> =
        names.mapNotNull { name -> firstOrNull { it.name == name } }
}

// Сервер и mftlrs не нашли общего алгоритма SSH — обычно у сервера только устаревшие
class SshAlgorithmsMismatchException(cause: TransportException) : IOException(cause.message, cause)

private const val MAX_CAUSES = 16 // цепочка с циклом не повесит

// sshj сообщает о неудачном согласовании так: Proposal.firstMatch
internal fun Throwable.sshAlgorithmsMismatch(): TransportException? =
    generateSequence(this) { it.cause }.take(MAX_CAUSES).firstNotNullOfOrNull { e ->
        (e as? TransportException)?.takeIf { e.message?.startsWith("Unable to reach a settlement") == true }
    }