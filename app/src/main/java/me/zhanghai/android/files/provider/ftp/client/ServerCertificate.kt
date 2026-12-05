/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale
import javax.security.auth.x500.X500Principal

// Сертификат сервера FTPS: сам сертификат (DER в Base64) — для сравнения и показа. Отпечаток SHA-256 — как у браузеров
// и openssl x509 -fingerprint -sha256
data class ServerCertificate(val data: String) {
    val x509: X509Certificate
        get() = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(data))) as X509Certificate

    val fingerprint: String
        get() = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(data))
            .joinToString(":") { "%02X".format(it) }

    // Кому выдан: CN, без него — имя целиком
    val subjectName: String
        get() = x509.subjectX500Principal.commonName ?: x509.subjectX500Principal.name

    override fun toString(): String = data

    companion object {
        fun of(certificate: X509Certificate): ServerCertificate =
            ServerCertificate(Base64.getEncoder().encodeToString(certificate.encoded))
    }
}

private const val SAN_DNS = 2
private const val SAN_IP = 7
private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
private val COMMON_NAME = Regex("""(?:^|,)CN=((?:\\.|[^,])*)""")

private val X500Principal.commonName: String?
    get() = COMMON_NAME.find(getName(X500Principal.RFC2253))?.groupValues?.get(1)?.replace("\\", "")

// Подходит ли сертификат к имени или адресу сервера: имена и адреса из subjectAltName («*.» — один уровень имени), если
// имён в нём нет — CN. Адрес сравнивается только с адресами: в DNS не ходит
internal fun X509Certificate.matchesHost(host: String): Boolean {
    val bareHost = host.removeSurrounding("[", "]").trimEnd('.').lowercase(Locale.ROOT)
    val alternativeNames = subjectAlternativeNames.orEmpty()
    if (bareHost.matches(IPV4) || ':' in bareHost) {
        val address = InetAddress.getByName(bareHost)
        return alternativeNames.any { it[0] == SAN_IP && InetAddress.getByName(it[1] as String) == address }
    }
    val dnsNames = alternativeNames.filter { it[0] == SAN_DNS }.map { it[1] as String }
    val names = dnsNames.ifEmpty { listOfNotNull(subjectX500Principal.commonName) }
    return names.any { matchesName(bareHost, it.trimEnd('.').lowercase(Locale.ROOT)) }
}

private fun matchesName(host: String, pattern: String): Boolean {
    if (!pattern.startsWith("*.")) return host == pattern
    val suffix = pattern.substring(1) // «.home.arpa»
    val label = host.removeSuffix(suffix)
    return host.endsWith(suffix) && label.isNotEmpty() && '.' !in label
}
