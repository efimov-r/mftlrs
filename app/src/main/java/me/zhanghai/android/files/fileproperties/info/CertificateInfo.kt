/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.util.toHexString
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import javax.security.auth.x500.X500Principal

// Раздел «Сертификат»: X.509 в PEM, DER или PKCS #7 — первый сертификат (кому и кем выдан, срок, алгоритмы, серийный
// номер, отпечатки) и сколько их в файле. В файле ключ, а не сертификат, — так и пишем
internal object CertificateInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val bytes = file.path.readAllBytesUpTo(MAX_CERTIFICATE_FILE_SIZE)
        val certificates = try {
            CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(bytes))
                .filterIsInstance<X509Certificate>()
        } catch (e: Exception) {
            emptyList()
        }
        val certificate = certificates.firstOrNull()
            ?: return listOf(field(R.string.file_properties_basic_contents, res(R.string.file_properties_info_no_certificates)))

        return buildList {
            this += principalField(R.string.file_properties_info_issued_to, certificate.subjectX500Principal)
            this += principalField(R.string.file_properties_info_issued_by, certificate.issuerX500Principal)
            val now = Instant.now()
            val notBefore = certificate.notBefore.toInstant()
            val notAfter = certificate.notAfter.toInstant()
            this += field(
                R.string.file_properties_info_valid,
                InfoText.Join(listOf(InfoText.Time(notBefore), InfoText.Time(notAfter)), InfoSeparator.DASH),
                errorText = when {
                    now.isAfter(notAfter) -> res(R.string.file_properties_info_expired)
                    now.isBefore(notBefore) -> res(R.string.file_properties_info_not_yet_valid)
                    else -> null
                },
            )
            addText(R.string.file_properties_info_signature_algorithm, certificate.sigAlgName, isCopyable = false)
            this += field(R.string.file_properties_info_public_key, plain(publicKeyText(certificate)))
            val serial = certificate.serialNumber.toString(16).uppercase()
            this += field(R.string.file_properties_info_serial, plain(serial), copyText = serial, isMonospace = true)
            for ((algorithm, label) in listOf("SHA-256" to "SHA-256", "SHA-1" to "SHA-1")) {
                val digest = MessageDigest.getInstance(algorithm).digest(certificate.encoded).toHexString()
                this += InfoField(plain(label), plain(digest), copyText = digest, isMonospace = true)
            }
            if (certificates.size > 1) addNumber(R.string.file_properties_info_certificate_count, certificates.size.toLong())
        }
    }

    // Значение — CN (нет — O, нет и его — всё имя), под ним — организация и остальное имя
    private fun principalField(label: Int, principal: X500Principal): InfoField {
        val name = principal.getName(X500Principal.RFC2253)
        val attributes = parseDistinguishedName(name)
        val commonName = attributes["CN"] ?: attributes["O"]
        return field(
            label,
            plain(commonName ?: name),
            copyText = name,
            supportingText = if (commonName != null && attributes["CN"] != null) attributes["O"]?.let { plain(it) } else null,
        )
    }

    private fun publicKeyText(certificate: X509Certificate): String {
        val key = certificate.publicKey
        val bits = when (key) {
            is RSAPublicKey -> key.modulus.bitLength()
            is ECPublicKey -> key.params.curve.field.fieldSize
            else -> null
        }
        return listOfNotNull(key.algorithm, bits?.toString()).joinToString(" ")
    }
}

// RFC 2253: «CN=Name,O=Org\, Inc.,C=US» — пары через запятую (экранированная — часть значения); первое значение
// каждого ключа
internal fun parseDistinguishedName(name: String): Map<String, String> {
    val attributes = mutableMapOf<String, String>()
    val current = StringBuilder()
    var isEscaped = false
    fun flush() {
        val pair = current.toString()
        val separator = pair.indexOf('=')
        if (separator > 0) attributes.putIfAbsent(pair.substring(0, separator).trim().uppercase(), pair.substring(separator + 1).trim())
        current.clear()
    }
    for (char in name) {
        when {
            isEscaped -> {
                current.append(char)
                isEscaped = false
            }
            char == '\\' -> isEscaped = true
            char == ',' || char == '+' -> flush()
            else -> current.append(char)
        }
    }
    flush()
    return attributes
}

private const val MAX_CERTIFICATE_FILE_SIZE = 4 * 1024 * 1024
