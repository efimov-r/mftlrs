/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

class ServerCertificateTest {
    // Сделаны openssl req -x509: с subjectAltName (DNS nas.local, *.home.arpa, IP 192.168.1.5) и только с CN
    private val withNames = certificate(
        """
        -----BEGIN CERTIFICATE-----
        MIIDNDCCAhygAwIBAgIUfSosA8EdMYoKRoFmPrrcaZhtOGMwDQYJKoZIhvcNAQEL
        BQAwFDESMBAGA1UEAwwJbmFzLmxvY2FsMCAXDTI2MTIwNTIxNDgzNVoYDzIxMjYx
        MTExMjE0ODM1WjAUMRIwEAYDVQQDDAluYXMubG9jYWwwggEiMA0GCSqGSIb3DQEB
        AQUAA4IBDwAwggEKAoIBAQDxCoX11USvTizQpmgdyKmf6YJ1c/UCDAI1qQjm74Hn
        savYfHAvFjGg1ZRHQ7Q4cKqEFDk92CKHSej5Uj16jeI4N+x7HlH/yfZ1L2xAfwPI
        UCAXRWF9G7X7MweVm/3nX/lfNW7lL3UFUmsdkzjmjPXnTWHzxjJ5Xign1SQScGcR
        pyhyvJlILUQpj6BftbyFK2StpouPLN8H1/FbJBK9TGFA4TcNYltkuXwf7zoCU7qw
        coUJZW4f+DTKXfyN9UUS9/WFHDu/IKn8ZhWw26J+bPQMtisZILWBKyQI9KvX7qqz
        O6CGMnLhRh+BI0X9FK+jAgTZ+x/KDUzSbUjf0wPYsFP5AgMBAAGjfDB6MB0GA1Ud
        DgQWBBSU7oTePewZ9mpqV15uJcbOuVI2EjAfBgNVHSMEGDAWgBSU7oTePewZ9mpq
        V15uJcbOuVI2EjAPBgNVHRMBAf8EBTADAQH/MCcGA1UdEQQgMB6CCW5hcy5sb2Nh
        bIILKi5ob21lLmFycGGHBMCoAQUwDQYJKoZIhvcNAQELBQADggEBAHubHFzMgaD0
        eQXeqL7ZQeiGfLI4njguNe6iKZG3uV76zT9ijFqiI/VIYND9opb60s6J54WUD+i3
        xNeVJLqul6pl+o5BWNzE12sFcGhv7r3npi112mDp+eqZjnsMiMwsl+vV/8lzKzMu
        N2HtdmTTlTi44BEjUzd3c2Bmt4LxLWVfUwv4L7cAcCChB2bzQey58qHSPphhRrs6
        3lctfVcyb0iyLk4jXVwzezU/S8D1cfBo4oqaeNkpJoBE5AYdibY5HqIGlJuXP4pz
        QTlU6dpYGrOWCbBN0vcHAjD5wuLPK4Tgq1b18sISFVazUj4d2ikzRBEU+zxK2Tzj
        a+W1r8wu/64=
        -----END CERTIFICATE-----
        """
    )

    private val commonNameOnly = certificate(
        """
        -----BEGIN CERTIFICATE-----
        MIIDEzCCAfugAwIBAgIUd5291fhSzUnVg/afyN8y0kEBOKIwDQYJKoZIhvcNAQEL
        BQAwGDEWMBQGA1UEAwwNY24tb25seS5sb2NhbDAgFw0yNjEyMDUyMTQ4MzZaGA8y
        MTI2MTExMTIxNDgzNlowGDEWMBQGA1UEAwwNY24tb25seS5sb2NhbDCCASIwDQYJ
        KoZIhvcNAQEBBQADggEPADCCAQoCggEBAJ5nD6751qD8HG+mUNCnnamaCALNCoJu
        td+oFobCnuCJ4hnh3h9Bwqat37n4rVEZCtz7AQDyWvvC7S5iD6dbpSlYEHxaqn/T
        L+gMaDQnWIS1zjf7dNgkj2Qh9u+H6AJGM5+Xa6ARJAEfw5skoS21Taf3il461kEU
        cAfeMmJSSASjR6G45tgx7Xx1eg9Hu0IWZKG+JIdvkemvLVEElAt/08lhqpY4ptqb
        2VPldwL2FdlyPnQuolwHjjDR/wx+x0R57695YErOgXATLK48Hz+FK1YvQEs9B6ZV
        hYl0QEepgGoKOsoZ/9oP1gKJu8J12DFBZ/OQdqxDsiKPPVsJwp6t0eUCAwEAAaNT
        MFEwHQYDVR0OBBYEFAHKcod7Rx8ChlLP6JVXev5iOdFRMB8GA1UdIwQYMBaAFAHK
        cod7Rx8ChlLP6JVXev5iOdFRMA8GA1UdEwEB/wQFMAMBAf8wDQYJKoZIhvcNAQEL
        BQADggEBAEK+80sJQb7ro7uQAGPaZqHZmb3gS2S8/lKwCBOE7t87DhBdQj6SA/o4
        yX0x7TjH1XlxTGYPxbhIWsr9OAHWud+9ht9Se9BYVisv1kACb9t+JubPsTI5txDy
        /QqafiV5NySbzYbCAGGUBNIZh3U2w4R/Kd3QMshcGY/ZdCTe+rxZVzCMfIfXrjRO
        puWt6BdKC5z/ferJq5BLujh2LpL9OaZzfqGaPXkZIX8fZg061xD5eYJek9l6oCF8
        ZAE25FxAide6SFvlWPV3mab0eDoLIO6P9FMZ1pRYrMzl45pnPIQnd8T3foBmU0g4
        JfVqLHnTHHLTaqKSqBukeEGmJp0KVa8=
        -----END CERTIFICATE-----
        """
    )

    private fun certificate(pem: String): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(pem.trimIndent().byteInputStream())
            as X509Certificate

    @Test
    fun fingerprint_asOpenSsl() { // openssl x509 -fingerprint -sha256
        assertEquals(
            "A4:B0:64:BE:46:D1:67:39:2F:56:8E:55:F8:FB:C0:8D:5D:7B:B8:18:65:A2:C5:E0:AB:DC:D0:2E:65:EF:2C:53",
            ServerCertificate.of(withNames).fingerprint,
        )
    }

    @Test
    fun subjectName_roundTrip() {
        val certificate = ServerCertificate.of(withNames)
        assertEquals("nas.local", certificate.subjectName)
        assertEquals("cn-only.local", ServerCertificate.of(commonNameOnly).subjectName)
        assertEquals(withNames, ServerCertificate(certificate.data).x509)
    }

    @Test
    fun matchesHost_alternativeNames() {
        assertTrue(withNames.matchesHost("nas.local"))
        assertTrue(withNames.matchesHost("NAS.local."))
        assertTrue(withNames.matchesHost("x.home.arpa"))
        assertFalse(withNames.matchesHost("a.b.home.arpa")) // «*.» — один уровень
        assertFalse(withNames.matchesHost("home.arpa"))
        assertTrue(withNames.matchesHost("192.168.1.5"))
        assertFalse(withNames.matchesHost("192.168.1.6"))
        assertFalse(withNames.matchesHost("other.local"))
    }

    @Test
    fun matchesHost_commonNameWithoutAlternativeNames() {
        assertTrue(commonNameOnly.matchesHost("cn-only.local"))
        assertFalse(commonNameOnly.matchesHost("nas.local"))
        assertFalse(commonNameOnly.matchesHost("192.168.1.5"))
    }

    @Test
    fun trustManager_systemTrusted() {
        val store = FakeStore()
        trustManager("nas.local", store, systemFailure = null).checkServerTrusted(arrayOf(withNames), "RSA")
        assertNull(store.rejection) // подтверждённый системой не запоминается и не спрашивается
    }

    @Test
    fun trustManager_wrongName() {
        assertEquals(CertificateRejectReason.WRONG_NAME, reject("other.local", FakeStore(), systemFailure = null).reason)
    }

    @Test
    fun trustManager_notTrusted_and_expired() {
        val store = FakeStore()
        val trustManager = trustManager("nas.local", store, CertificateException("self-signed"))
        val exception = assertThrows(CertificateRejectedException::class.java) {
            trustManager.checkServerTrusted(arrayOf(withNames), "RSA")
        }
        assertEquals(CertificateRejectReason.NOT_TRUSTED, exception.rejection.reason)
        assertEquals("rejected nas.local:21", exception.userMessage)
        assertEquals(exception, trustManager.rejectedException)

        val expired = CertificateException("expired", CertificateExpiredException("NotAfter"))
        assertEquals(CertificateRejectReason.EXPIRED, reject("nas.local", FakeStore(), expired).reason)
    }

    @Test
    fun trustManager_accepted_and_changed() {
        val store = FakeStore()
        store.accepted = ServerCertificate.of(withNames)
        trustManager("nas.local", store, CertificateException("self-signed"))
            .checkServerTrusted(arrayOf(withNames), "RSA") // принят человеком — без проверки системой

        store.accepted = ServerCertificate.of(commonNameOnly)
        val rejection = reject("nas.local", store, CertificateException("self-signed"))
        assertEquals(CertificateRejectReason.CHANGED, rejection.reason)
        assertEquals(ServerCertificate.of(commonNameOnly), rejection.acceptedCertificate)
    }

    @Test
    fun certificateRejectedException_throughWrappers() {
        val rejection = CertificateRejection(
            "nas.local", 21, ServerCertificate.of(withNames), null, CertificateRejectReason.NOT_TRUSTED,
        )
        val rejected = CertificateRejectedException(rejection, "текст для человека")
        val wrapped = java.io.IOException(rejected.userMessage, javax.net.ssl.SSLHandshakeException("x").apply {
            initCause(rejected)
        })
        assertEquals("текст для человека", wrapped.certificateRejectedException()?.userMessage)
        assertNull(java.io.IOException("x").certificateRejectedException())
    }

    private fun trustManager(host: String, store: FakeStore, systemFailure: CertificateException?) =
        StoreTrustManager(host, 21, store, FakeSystemTrustManager(systemFailure))

    private fun reject(host: String, store: FakeStore, systemFailure: CertificateException?): CertificateRejection =
        assertThrows(CertificateRejectedException::class.java) {
            trustManager(host, store, systemFailure).checkServerTrusted(arrayOf(withNames), "RSA")
        }.rejection

    private class FakeSystemTrustManager(private val failure: CertificateException?) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {}

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            failure?.let { throw it }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private class FakeStore : CertificateStore {
        var accepted: ServerCertificate? = null
        var rejection: CertificateRejection? = null

        override fun getAcceptedCertificate(host: String, port: Int): ServerCertificate? = accepted

        override fun onCertificateRejected(rejection: CertificateRejection): String {
            this.rejection = rejection
            return "rejected ${rejection.host}:${rejection.port}"
        }
    }
}
