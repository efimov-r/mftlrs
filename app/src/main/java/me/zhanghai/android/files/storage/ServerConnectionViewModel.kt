/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.net.InetAddresses
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.ftp.client.certificateRejectedException
import me.zhanghai.android.files.provider.sftp.client.hostKeyChangedMessage
import java.net.Inet4Address
import java.net.InetAddress

// «Соединиться и добавить» в форме сервера — ViewModel страницы: открыть корень сервера и прочитать список. На время
// проверки сервер — во временных у своего аутентификатора (в списке хранилищ его ещё нет). «Отменить» и уход со
// страницы отменяют проверку. Не вышло — почему (ServerConnectionProblem) и что видно по сети телефона
internal class ServerConnectionViewModel : ViewModel() {
    private val _state = MutableStateFlow(ServerConnectionState())
    val state: StateFlow<ServerConnectionState> = _state.asStateFlow()

    private var job: Job? = null

    fun connect(server: Storage) {
        if (_state.value.isConnecting) return
        _state.value = ServerConnectionState(isConnecting = true)
        job = viewModelScope.launch {
            _state.value = try {
                runInterruptible(Dispatchers.IO) { checkConnection(server) }
                ServerConnectionState(connected = server)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Отменили, а блокирующий вызов доработал с ошибкой (runInterruptible отдаёт её, а не отмену) — ошибка
                // уже не нужна
                ensureActive()
                Log.w(LOG_TAG, "Не удалось соединиться с ${server.description}", e)
                ServerConnectionState(error = withContext(Dispatchers.IO) { createError(server, e) })
            }
        }
    }

    // Соединение висит (FTP ждёт до минуты) — бросить его; начатый вызов библиотеки доходит сам в фоне
    fun cancel() {
        job?.cancel()
        job = null
        _state.value = ServerConnectionState()
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun consumeConnected() {
        _state.update { it.copy(connected = null) }
    }

    private fun checkConnection(server: Storage) {
        setTransient(server, isAdded = true)
        try {
            val path = server.path!!
            path.fileSystem.use { path.newDirectoryStream().use { it.toList() } }
        } finally {
            setTransient(server, isAdded = false)
        }
    }

    private fun setTransient(server: Storage, isAdded: Boolean) {
        when (server) {
            is FtpServer -> if (isAdded) {
                FtpServerAuthenticator.addTransientServer(server)
            } else {
                FtpServerAuthenticator.removeTransientServer(server)
            }
            is SftpServer -> if (isAdded) {
                SftpServerAuthenticator.addTransientServer(server)
            } else {
                SftpServerAuthenticator.removeTransientServer(server)
            }
            is SmbServer -> if (isAdded) {
                SmbServerAuthenticator.addTransientServer(server)
            } else {
                SmbServerAuthenticator.removeTransientServer(server)
            }
            is WebDavServer -> if (isAdded) {
                WebDavServerAuthenticator.addTransientServer(server)
            } else {
                WebDavServerAuthenticator.removeTransientServer(server)
            }
            else -> error("Не сервер: $server")
        }
    }

    // Ошибка для формы. Подсказки о сети — только к «не найден», «не ответил», «отказ» и только по частному адресу:
    // имя без IP в DNS не ищется заново, кроме уже найденного системой
    private fun createError(server: Storage, exception: Exception): ServerConnectionError {
        val target = server.connectionTarget()
        val problem = exception.serverConnectionProblem()
        val hints = try {
            networkHints(problem, target.host)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Не удалось проверить сеть", e)
            emptyList()
        }
        return ServerConnectionError(
            problem = problem,
            reason = exception.serverConnectionReason(),
            host = target.host,
            port = target.port,
            path = serverPathFieldText(target.relativePath),
            service = target.service,
            networkHints = hints,
            hostKeyChangedMessage = exception.hostKeyChangedMessage(),
            certificateRejected = exception.certificateRejectedException()?.let {
                ServerCertificateRejected(it.rejection.host, it.rejection.port, it.userMessage)
            },
        )
    }

    private fun networkHints(problem: ServerConnectionProblem, host: String): List<ServerNetworkHint> {
        if (problem != ServerConnectionProblem.NOT_FOUND && problem != ServerConnectionProblem.NO_RESPONSE &&
            problem != ServerConnectionProblem.REFUSED) {
            return emptyList()
        }
        val network = PhoneNetwork.read()
        val bareHost = host.removeSurrounding("[", "]")
        val isNumeric = InetAddresses.isNumericAddress(bareHost)
        if (problem == ServerConnectionProblem.NOT_FOUND) {
            val dnsServer = network.privateDnsServerName ?: return emptyList()
            return if (isNumeric) emptyList() else listOf(ServerNetworkHint.PrivateDns(dnsServer))
        }
        val address = try {
            if (isNumeric) InetAddresses.parseNumericAddress(bareHost) else InetAddress.getByName(bareHost)
        } catch (e: Exception) {
            null
        }
        if (address !is Inet4Address || !address.isSiteLocalAddress) return emptyList()
        val hints = mutableListOf<ServerNetworkHint>()
        val subnet = network.subnet
        if (problem == ServerConnectionProblem.NO_RESPONSE && subnet != null && address !in subnet) {
            hints += ServerNetworkHint.OutsideNetwork(subnet.toString())
        }
        if (network.isVpnActive && PhoneNetwork.isRoutedThroughVpn(address)) {
            hints += ServerNetworkHint.Vpn
        }
        return hints
    }

    companion object {
        private const val LOG_TAG = "ServerConnection"
    }
}

internal data class ServerConnectionState(
    val isConnecting: Boolean = false,
    val error: ServerConnectionError? = null,
    val connected: Storage? = null, // соединение есть — страница добавляет сервер и уходит
)

// Не удалось соединиться: что случилось, ответ системы и то, к чему подставляются тексты (адрес, порт, путь, служба)
internal data class ServerConnectionError(
    val problem: ServerConnectionProblem,
    val reason: String,
    val host: String,
    val port: Int,
    val path: String, // с «/» в начале
    val service: String, // SMB, FTP, SSH, WebDAV
    val networkHints: List<ServerNetworkHint>,
    val hostKeyChangedMessage: String? = null, // HOST_KEY_CHANGED: текст с отпечатками (SftpKnownHosts)
    val certificateRejected: ServerCertificateRejected? = null, // CERTIFICATE_REJECTED: форма даёт довериться
)

// Сертификат FTPS не подтверждён: чей и текст с причиной и отпечатком (FtpsCertificates)
internal data class ServerCertificateRejected(val host: String, val port: Int, val message: String)

internal sealed interface ServerNetworkHint {
    // Адрес сервера не из подсети телефона
    data class OutsideNetwork(val subnet: String) : ServerNetworkHint

    // Запрос к серверу, похоже, ушёл в VPN
    data object Vpn : ServerNetworkHint

    // Строгий частный DNS: локальные имена через него не находятся
    data class PrivateDns(val serverName: String) : ServerNetworkHint
}

private data class ServerConnectionTarget(
    val host: String,
    val port: Int,
    val relativePath: String,
    val service: String,
)

private fun Storage.connectionTarget(): ServerConnectionTarget =
    when (this) {
        is FtpServer -> ServerConnectionTarget(authority.host, authority.port, relativePath, "FTP")
        is SftpServer -> ServerConnectionTarget(authority.host, authority.port, relativePath, "SSH")
        is SmbServer -> ServerConnectionTarget(authority.host, authority.port, relativePath, SMB_SERVICE)
        is WebDavServer -> ServerConnectionTarget(authority.host, authority.port, relativePath, "WebDAV")
        else -> error("Не сервер: $this")
    }
