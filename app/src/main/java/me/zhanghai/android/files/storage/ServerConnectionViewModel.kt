/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.net.InetAddresses
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import at.bitfire.dav4jvm.exception.DavException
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
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.ServerCheckResult
import me.zhanghai.android.files.provider.common.ServerResponses
import me.zhanghai.android.files.provider.common.StorageSpace
import me.zhanghai.android.files.provider.ftp.FtpPath
import me.zhanghai.android.files.provider.ftp.client.certificateRejectedException
import me.zhanghai.android.files.provider.ftp.toFileSystemExceptionForFtp
import me.zhanghai.android.files.provider.sftp.SftpPath
import me.zhanghai.android.files.provider.sftp.client.hostKeyChangedMessage
import me.zhanghai.android.files.provider.smb.SmbPath
import me.zhanghai.android.files.provider.webdav.WebDavPath
import me.zhanghai.android.files.provider.webdav.toFileSystemException
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import me.zhanghai.android.files.provider.ftp.client.Client as FtpClient
import me.zhanghai.android.files.provider.sftp.client.Client as SftpClient
import me.zhanghai.android.files.provider.sftp.client.ClientException as SftpClientException
import me.zhanghai.android.files.provider.smb.client.Client as SmbClient
import me.zhanghai.android.files.provider.smb.client.ClientException as SmbClientException
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient

private val log = Logger("Storage")

// Проверка соединения с сервером — ViewModel страницы: формы («Соединиться и добавить», «Сохранить») и страницы сервера
// (↻ у строки места). Новое соединение мимо открытых (checkServerConnection); удача — в ServerResponses (время короткого
// запроса) и место в итоге.
// «Отменить» и уход со страницы отменяют проверку. Не вышло — почему (ServerConnectionProblem) и что видно по сети
// телефона
internal class ServerConnectionViewModel : ViewModel() {
    private val _state = MutableStateFlow(ServerConnectionState())
    val state: StateFlow<ServerConnectionState> = _state.asStateFlow()

    private var job: Job? = null

    fun connect(server: Storage) {
        if (_state.value.isConnecting) return
        _state.value = ServerConnectionState(isConnecting = true)
        job = viewModelScope.launch {
            _state.value = try {
                val result = runInterruptible(Dispatchers.IO) { checkServerConnection(server) }
                serverAuthority(server)?.let { ServerResponses.record(it, result.responseMillis) }
                ServerConnectionState(connected = serverConnected(server, result))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Отменили, а блокирующий вызов доработал с ошибкой (runInterruptible отдаёт её, а не отмену) — ошибка
                // уже не нужна
                ensureActive()
                log.w(e) { "Не удалось соединиться с ${server.description}" }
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

    // Ошибка для формы. Подсказки о сети — только к «не найден», «не ответил», «отказ» и только по частному адресу:
    // имя без IP в DNS не ищется заново, кроме уже найденного системой
    private fun createError(server: Storage, exception: Exception): ServerConnectionError {
        val target = server.connectionTarget()
        val problem = exception.serverConnectionProblem()
        val hints = try {
            networkHints(problem, target.host)
        } catch (e: Exception) {
            log.w(e) { "Не удалось проверить сеть" }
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
}

// Новое соединение с сервером мимо открытых (владелец, 2026-12-06, вариант «Б»): клиенты держат соединения по адресу и
// пользователю — без пароля и ключа — и переиспользуют живые, через них вход, ключ SFTP и сертификат FTPS не
// перепроверились бы. Пароль — прямо из сервера (его может ещё не быть в списке хранилищ); ошибки — такими же
// FileSystemException, как у списка папки, чтобы ServerConnectionProblem узнал причину. В итоге — ведёт ли путь
// сервера на файл, место и время короткого запроса
@Throws(IOException::class)
private fun checkServerConnection(server: Storage): ServerCheckResult {
    val path = server.path!!
    return when (server) {
        is FtpServer -> try {
            FtpClient.checkConnection(path as FtpPath, server.password)
        } catch (e: IOException) {
            throw e.toFileSystemExceptionForFtp(path.toString())
        }
        is SftpServer -> try {
            SftpClient.checkConnection(path as SftpPath, server.authentication)
        } catch (e: SftpClientException) {
            throw e.toFileSystemException(path.toString())
        }
        is SmbServer -> try {
            SmbClient.checkConnection(path as SmbPath, server.password)
        } catch (e: SmbClientException) {
            throw e.toFileSystemException(path.toString())
        }
        is WebDavServer -> try {
            WebDavClient.checkConnection(path as WebDavPath, server.authentication)
        } catch (e: DavException) {
            throw e.toFileSystemException(path.toString())
        }
        else -> error("Не сервер: $server")
    }
}

internal data class ServerConnectionState(
    val isConnecting: Boolean = false,
    val error: ServerConnectionError? = null,
    val connected: ServerConnected? = null, // соединение есть — форма сохраняет сервер и уходит, страница показывает время
)

// Соединение есть: с каким сервером, место (null — сервер не сообщает) и время короткого запроса. Путь вёл на файл —
// сервер уже с родительской папкой, fileName — имя файла, его подсветить (ссылка на файл)
internal data class ServerConnected(
    val server: Storage,
    val space: StorageSpace? = null,
    val responseMillis: Long? = null,
    val fileName: String? = null,
)

// Путь сервера — файл: сохраняется его папка (хранилище — всегда папка), имя файла — для подсветки. Файл в корне
// (у SMB — сама общая папка не файл) — родителя нет, путь как есть
private fun serverConnected(server: Storage, result: ServerCheckResult): ServerConnected {
    val relativePath = server.serverRelativePath()
    if (!result.isFile || relativePath.isEmpty()) {
        return ServerConnected(server, result.space, result.responseMillis)
    }
    val parentPath = relativePath.substringBeforeLast('/', "")
    val fileName = relativePath.substringAfterLast('/')
    return ServerConnected(server.withServerRelativePath(parentPath), result.space, result.responseMillis, fileName)
}

// Ключ сервера в ServerResponses — Authority его клиента; не сервер — null
internal fun serverAuthority(storage: Storage): Any? =
    when (storage) {
        is FtpServer -> storage.authority
        is SftpServer -> storage.authority
        is SmbServer -> storage.authority
        is WebDavServer -> storage.authority
        else -> null
    }

private fun Storage.serverRelativePath(): String =
    when (this) {
        is FtpServer -> relativePath
        is SftpServer -> relativePath
        is SmbServer -> relativePath
        is WebDavServer -> relativePath
        else -> error("Не сервер: $this")
    }

private fun Storage.withServerRelativePath(relativePath: String): Storage =
    when (this) {
        is FtpServer -> FtpServer(id, customName, authority, password, relativePath, isVisible, isInSystemPicker)
        is SftpServer ->
            SftpServer(id, customName, authority, authentication, relativePath, isVisible, isInSystemPicker)
        is SmbServer -> SmbServer(id, customName, authority, password, relativePath, isVisible, isInSystemPicker)
        is WebDavServer ->
            WebDavServer(id, customName, authority, authentication, relativePath, isVisible, isInSystemPicker)
        else -> error("Не сервер: $this")
    }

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
    val timeMillis: Long = System.currentTimeMillis(), // когда не ответил — «Не ответил 1 мин назад»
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
