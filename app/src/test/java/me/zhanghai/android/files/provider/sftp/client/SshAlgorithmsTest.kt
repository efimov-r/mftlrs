/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import net.schmizz.sshj.common.Factory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshAlgorithmsTest {
    private val config = SshAlgorithms.createConfig()

    private fun names(factories: List<Factory.Named<*>>) = factories.map { it.name }

    @Test
    fun ciphers_onlyModern_inOpenSshOrder() {
        val ciphers = names(config.cipherFactories)
        assertEquals("chacha20-poly1305@openssh.com", ciphers.first())
        assertTrue(ciphers.all { it in SshAlgorithms.CIPHERS })
        assertTrue("aes256-ctr" in ciphers)
        assertFalse(ciphers.any { "cbc" in it || "3des" in it || "arcfour" in it || "blowfish" in it })
    }

    @Test
    fun macs_preferSha2Etm_withoutMd5() {
        val macs = names(config.getMACFactories())
        assertEquals("hmac-sha2-256-etm@openssh.com", macs.first())
        assertFalse(macs.any { "md5" in it || "ripemd" in it || it.endsWith("-96") })
        assertEquals("hmac-sha1", macs.last())
    }

    @Test
    fun keyExchange_withoutSha1_keepsCurve25519First() {
        val kex = names(config.keyExchangeFactories)
        assertEquals("curve25519-sha256", kex.first())
        assertTrue(kex.none { it in SshAlgorithms.WEAK_KEY_EXCHANGES })
        assertTrue("diffie-hellman-group14-sha256" in kex)
        assertTrue("ext-info-c" in kex) // без него не будет подписи rsa-sha2 при входе по ключу RSA
    }

    @Test
    fun hostKeys_withoutSha1RsaAndDsa() {
        val keys = names(config.keyAlgorithms)
        assertTrue(keys.none { it in SshAlgorithms.WEAK_KEY_ALGORITHMS })
        assertTrue("ssh-ed25519" in keys)
        assertTrue("rsa-sha2-512" in keys)
        assertTrue("rsa-sha2-256" in keys)
    }

    @Test
    fun knownRsaHostKey_usesSha2Signatures() {
        assertEquals(listOf("rsa-sha2-512", "rsa-sha2-256"), SshAlgorithms.hostKeyAlgorithmsOf("ssh-rsa"))
        assertEquals(listOf("ssh-ed25519"), SshAlgorithms.hostKeyAlgorithmsOf("ssh-ed25519"))
    }
}