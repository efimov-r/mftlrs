/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType

// Ключ хоста SSH: тип («ssh-ed25519») и ключ в формате SSH в Base64 — как строка known_hosts без имени хоста.
// Сравнивается целиком; отпечаток — для показа, как у OpenSSH (ssh-keygen -l)
data class HostKey(val type: String, val data: String) {
    val fingerprint: String
        get() {
            val digest = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(data))
            return FINGERPRINT_PREFIX + Base64.getEncoder().withoutPadding().encodeToString(digest)
        }

    // Тип для человека: ED25519, RSA, ECDSA
    val typeName: String
        get() = when {
            type == "ssh-ed25519" -> "ED25519"
            type == "ssh-rsa" -> "RSA"
            type.startsWith("ecdsa-") -> "ECDSA"
            type == "ssh-dss" -> "DSA"
            else -> type
        }

    override fun toString(): String = "$type $data"

    companion object {
        private const val FINGERPRINT_PREFIX = "SHA256:"

        fun of(key: PublicKey): HostKey {
            val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
            return HostKey(KeyType.fromKey(key).toString(), Base64.getEncoder().encodeToString(blob))
        }

        // «тип ключ», как toString; не разобрать — null
        fun parse(text: String): HostKey? {
            val parts = text.trim().split(' ')
            if (parts.size != 2 || parts.any { it.isEmpty() }) return null
            return HostKey(parts[0], parts[1])
        }
    }
}
