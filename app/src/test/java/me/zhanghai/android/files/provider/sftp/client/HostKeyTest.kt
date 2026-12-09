/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.PublicKey

class HostKeyTest {
    // Ключ и отпечаток — из ssh-keygen (OpenSSH): ssh-keygen -t ed25519, ssh-keygen -lf
    private val ed25519 = HostKey("ssh-ed25519", "AAAAC3NzaC1lZDI1NTE5AAAAIP9s8pCKTBgWwKq6uRg8nrHTS45jUduLwlaSN+GTY6Z0")

    private fun rsaKey(): PublicKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair().public

    @Test
    fun fingerprint_asOpenSsh() {
        assertEquals("SHA256:FmBqwUE4BoW22q2l6+m5LhhjDSKQ9G13fXynNeZymTE", ed25519.fingerprint)
    }

    @Test
    fun parse_toString_roundTrip() {
        assertEquals(ed25519, HostKey.parse(ed25519.toString()))
        assertNull(HostKey.parse("ssh-ed25519"))
        assertNull(HostKey.parse(""))
        assertNull(HostKey.parse("a b c"))
    }

    @Test
    fun typeName() {
        assertEquals("ED25519", ed25519.typeName)
        assertEquals("RSA", HostKey("ssh-rsa", "AAAA").typeName)
        assertEquals("ECDSA", HostKey("ecdsa-sha2-nistp256", "AAAA").typeName)
        assertEquals("x-unknown", HostKey("x-unknown", "AAAA").typeName)
    }

    @Test
    fun of_publicKey() {
        val key = rsaKey()
        val hostKey = HostKey.of(key)
        assertEquals("ssh-rsa", hostKey.type)
        assertEquals(hostKey, HostKey.of(key))
        assertEquals(hostKey, HostKey.parse(hostKey.toString()))
        assertFalse(hostKey == HostKey.of(rsaKey()))
    }

    @Test
    fun verifier_rememberAcceptRefuse() {
        val store = FakeStore()
        val first = rsaKey()
        val second = rsaKey()

        val unknown = StoreHostKeyVerifier(store)
        assertEquals(emptyList<String>(), unknown.findExistingAlgorithms("nas", 22))
        assertTrue(unknown.verify("nas", 22, first)) // ключа нет — запомнить
        assertEquals(HostKey.of(first), store.keys["nas:22"])

        val same = StoreHostKeyVerifier(store)
        assertEquals(listOf("rsa-sha2-512", "rsa-sha2-256"), same.findExistingAlgorithms("nas", 22)) // тот же ключ, подпись SHA-2
        assertTrue(same.verify("nas", 22, first))
        assertNull(same.changedException)

        val changed = StoreHostKeyVerifier(store)
        assertFalse(changed.verify("nas", 22, second))
        val exception = changed.changedException!!
        assertEquals(HostKey.of(first), exception.knownKey)
        assertEquals(HostKey.of(second), exception.newKey)
        assertEquals("changed nas:22", exception.userMessage)
        assertEquals(HostKey.of(first), store.keys["nas:22"]) // известный не заменён — ждёт решения человека
    }

    @Test
    fun hostKeyChangedMessage_throughWrappers() {
        val changed = HostKeyChangedException("nas", 22, ed25519, ed25519, "текст для человека")
        val wrapped = java8.nio.file.FileSystemException("/", null, "x").apply {
            initCause(ClientException(changed.userMessage, changed))
        }
        assertEquals("текст для человека", wrapped.hostKeyChangedMessage())
        assertNull(java8.nio.file.FileSystemException("/").hostKeyChangedMessage())
    }

    private class FakeStore : HostKeyStore {
        val keys = mutableMapOf<String, HostKey>()

        override fun getHostKey(host: String, port: Int): HostKey? = keys["$host:$port"]

        override fun onNewHostKey(host: String, port: Int, key: HostKey) {
            keys["$host:$port"] = key
        }

        override fun onHostKeyChanged(host: String, port: Int, knownKey: HostKey, newKey: HostKey): String =
            "changed $host:$port"
    }
}
