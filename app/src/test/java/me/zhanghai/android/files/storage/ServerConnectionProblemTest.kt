/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.provider.sftp.client.ClientException
import me.zhanghai.android.files.provider.sftp.client.SshAlgorithmsMismatchException
import me.zhanghai.android.files.provider.sftp.client.sshAlgorithmsMismatch
import net.schmizz.sshj.transport.TransportException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

class ServerConnectionProblemTest {
    // Как провайдеры: исключение библиотеки — причина FileSystemException
    private fun wrapped(cause: Throwable): Throwable =
        FileSystemException("ftp://nas/", null, cause.message).apply { initCause(cause) }

    @Test
    fun network() {
        assertEquals(
            ServerConnectionProblem.NOT_FOUND,
            wrapped(UnknownHostException("Unable to resolve host \"nas\"")).serverConnectionProblem(),
        )
        assertEquals(
            ServerConnectionProblem.REFUSED,
            wrapped(ConnectException("failed to connect: ECONNREFUSED (Connection refused)")).serverConnectionProblem(),
        )
        assertEquals(
            ServerConnectionProblem.NO_RESPONSE,
            wrapped(ConnectException("failed to connect: ETIMEDOUT (Connection timed out)")).serverConnectionProblem(),
        )
        assertEquals(
            ServerConnectionProblem.NO_RESPONSE,
            wrapped(NoRouteToHostException("No route to host")).serverConnectionProblem(),
        )
        assertEquals(
            ServerConnectionProblem.NO_RESPONSE,
            wrapped(SocketTimeoutException("connect timed out")).serverConnectionProblem(),
        )
    }

    @Test
    fun server() {
        assertEquals(
            ServerConnectionProblem.AUTHENTICATION,
            AccessDeniedException("ftp://nas/", null, "530 Login incorrect.").serverConnectionProblem(),
        )
        assertEquals(
            ServerConnectionProblem.NO_FOLDER,
            NoSuchFileException("smb://nas/Photos", null, "STATUS_BAD_NETWORK_NAME").serverConnectionProblem(),
        )
        val certificate = SSLHandshakeException("handshake failed").apply {
            initCause(CertificateException("Trust anchor for certification path not found."))
        }
        assertEquals(ServerConnectionProblem.CERTIFICATE, wrapped(certificate).serverConnectionProblem())
        assertEquals(ServerConnectionProblem.OTHER, wrapped(IOException("Connection reset")).serverConnectionProblem())
    }

    @Test
    fun oldSshAlgorithms() {
        val settlement = TransportException(
            "Unable to reach a settlement of Client2ServerCipherAlgorithms: [aes128-ctr] and [aes128-cbc, 3des-cbc]"
        )
        val mismatch = settlement.sshAlgorithmsMismatch()!!
        assertEquals(
            ServerConnectionProblem.OLD_SSH_ALGORITHMS,
            wrapped(ClientException("message for people", SshAlgorithmsMismatchException(mismatch)))
                .serverConnectionProblem(),
        )
        // «Ответ системы» — какие алгоритмы предложил сервер
        assertEquals(settlement.message, wrapped(SshAlgorithmsMismatchException(mismatch)).serverConnectionReason())
        assertNull(TransportException("Broken transport; encountered EOF").sshAlgorithmsMismatch())
    }

    @Test
    fun reason_deepestMessage() {
        assertEquals("530 Login incorrect.", wrapped(IOException("530 Login incorrect.")).serverConnectionReason())
        assertEquals("IOException", IOException().serverConnectionReason())
    }

    @Test
    fun reason_hiddenWhenOnlyHost() {
        // Android на «имя не найдено» отвечает одним именем сервера
        assertEquals(false, isServerConnectionReasonShown(UnknownHostException("dfdd").serverConnectionReason(), "dfdd"))
        assertEquals(false, isServerConnectionReasonShown("NAS ", "nas"))
        assertEquals(false, isServerConnectionReasonShown("fe80::1", "[fe80::1]"))
        assertEquals(
            true,
            isServerConnectionReasonShown("Unable to resolve host \"dfdd\": No address associated with hostname", "dfdd"),
        )
        assertEquals(true, isServerConnectionReasonShown("HTTP 401 Unauthorized", "nas"))
    }
}
