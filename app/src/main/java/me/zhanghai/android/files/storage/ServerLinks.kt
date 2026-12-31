/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.compose.runtime.Composable
import java8.nio.file.Path
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.page.MftlrsPage
import java.net.URI
import java.util.Locale
import me.zhanghai.android.files.provider.ftp.client.Protocol as FtpProtocol
import me.zhanghai.android.files.provider.ftp.createFtpRootPath
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.sftp.createSftpRootPath
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.smb.createSmbRootPath
import me.zhanghai.android.files.provider.webdav.client.Protocol as WebDavProtocol
import me.zhanghai.android.files.provider.webdav.createWebDavRootPath

// Ссылки на серверы из других приложений (smb://, sftp://, ftp://, ftps://, ftpes://, dav://, davs://, webdav://,
// webdavs://; владелец, 2026-12-06): такой сервер уже есть — сразу путь из ссылки на нём, нет — форма с полями из ссылки.
// Схемы — в intent-filter SeparateFileListActivity

internal enum class ServerLinkType {
    FTP,
    SFTP,
    SMB,
    WEBDAV,
}

// Ссылка на сервер: протокол (у FTP — ftp, ftps, ftpes; у WebDAV — dav, davs), адрес, порт (нет в ссылке — порт
// протокола), пользователь и домен SMB (нет — null), путь без «/» по краям
internal data class ServerLink(
    val text: String,
    val type: ServerLinkType,
    val scheme: String,
    val host: String,
    val port: Int,
    val username: String?,
    val domain: String?,
    val relativePath: String,
)

// Сохранённый сервер для сравнения со ссылкой: то же, что в Authority, без пароля
internal data class ServerLinkCandidate(
    val id: Long,
    val type: ServerLinkType,
    val scheme: String,
    val host: String,
    val port: Int,
    val username: String,
    val domain: String?,
)

// Не ссылка на сервер (другая схема, нет адреса) — null
internal fun parseServerLink(text: String): ServerLink? {
    val address = parseServerAddress(text) ?: return null
    val (type, scheme, defaultPort) = when (address.scheme) {
        "smb" -> Triple(ServerLinkType.SMB, "smb", SmbAuthority.DEFAULT_PORT)
        "sftp" -> Triple(ServerLinkType.SFTP, "sftp", SftpAuthority.DEFAULT_PORT)
        "ftp", "ftps", "ftpes" -> {
            val protocol = FtpProtocol.fromScheme(address.scheme)
            Triple(ServerLinkType.FTP, protocol.scheme, protocol.defaultPort)
        }
        "dav", "webdav" -> Triple(ServerLinkType.WEBDAV, WebDavProtocol.DAV.scheme, WebDavProtocol.DAV.defaultPort)
        "davs", "webdavs" -> Triple(ServerLinkType.WEBDAV, WebDavProtocol.DAVS.scheme, WebDavProtocol.DAVS.defaultPort)
        else -> return null
    }
    val (domain, username) = if (type == ServerLinkType.SMB && address.username != null) {
        splitSmbUsername(address.username)
    } else {
        null to address.username
    }
    return ServerLink(
        text = text,
        type = type,
        scheme = scheme,
        host = URI::class.canonicalizeHost(address.host),
        port = address.port ?: defaultPort,
        username = username,
        domain = domain,
        relativePath = normalizeServerPath(address.path.orEmpty()),
    )
}

// Сервер ссылки среди сохранённых: тот же протокол, адрес и порт; пользователь (и домен SMB) — если есть в ссылке. Под
// ссылку подходят серверы с разными пользователями — какой открыть, не угадать: null, ссылка откроет форму
internal fun findServerLinkCandidate(link: ServerLink, candidates: List<ServerLinkCandidate>): ServerLinkCandidate? {
    val matches = candidates.filter { candidate ->
        candidate.type == link.type && candidate.scheme == link.scheme &&
            candidate.host.equals(link.host, ignoreCase = true) && candidate.port == link.port &&
            (link.username == null || candidate.username == link.username) &&
            (link.domain == null || candidate.domain.equals(link.domain, ignoreCase = true))
    }
    return matches.takeIf { m -> m.distinctBy { it.username to it.domain?.lowercase(Locale.ROOT) }.size == 1 }
        ?.first()
}

// «ДОМЕН;user» (ссылки smb://) и «ДОМЕН\user» (Windows) — домен и имя; без домена — null и имя
internal fun splitSmbUsername(text: String): Pair<String?, String> {
    val separator = text.indexOfFirst { it == ';' || it == '\\' }
    return if (separator > 0) text.substring(0, separator) to text.substring(separator + 1) else null to text
}

// Путь из ссылки на сохранённом сервере: от корня сервера, не от папки хранилища — та же учётная запись открывает любой
// путь. Подходящего сервера нет — null
internal fun findServerLinkPath(link: ServerLink, storages: List<Storage>): Path? {
    val candidates = storages.mapNotNull { it.toServerLinkCandidate() }
    val candidate = findServerLinkCandidate(link, candidates) ?: return null
    return storages.first { it.id == candidate.id }.serverRootPath()?.resolve(link.relativePath)
}

// Корень сервера, а не папка хранилища; не сервер — null
internal fun Storage.serverRootPath(): Path? =
    when (this) {
        is FtpServer -> authority.createFtpRootPath()
        is SftpServer -> authority.createSftpRootPath()
        is SmbServer -> authority.createSmbRootPath()
        is WebDavServer -> authority.createWebDavRootPath()
        else -> null
    }

// Форма открыта не из хранилищ — добавленный сервер сразу на главном экране, а не возврат к местам. По ссылке (link) —
// его папка (путь вёл на файл — папка файла, он подсвечен); с экрана ошибки (template) — та же папка, что на экране.
// Иначе null, форма как обычно. Такие формы — только в FileListRoot
@Composable
internal fun serverFormOnSaved(link: String?, template: Storage?): ((Storage, String?) -> Unit)? {
    if (link == null && template == null) return null
    val screen = LocalFileListViewModel.current
    return { server, fileName ->
        if (template != null) screen.onRemovedServerAdded(server) else screen.openAddedServer(server.path!!, fileName)
    }
}

// Форма добавления сервера с полями из ссылки
internal fun ServerLink.createFormPage(): MftlrsPage =
    when (type) {
        ServerLinkType.FTP -> FtpServerPage(link = text)
        ServerLinkType.SFTP -> SftpServerPage(link = text)
        ServerLinkType.SMB -> SmbServerPage(link = text)
        ServerLinkType.WEBDAV -> WebDavServerPage(link = text)
    }

private fun Storage.toServerLinkCandidate(): ServerLinkCandidate? =
    when (this) {
        is FtpServer -> ServerLinkCandidate(
            id, ServerLinkType.FTP, authority.protocol.scheme, authority.host, authority.port, authority.username, null,
        )
        is SftpServer -> ServerLinkCandidate(
            id, ServerLinkType.SFTP, "sftp", authority.host, authority.port, authority.username, null,
        )
        is SmbServer -> ServerLinkCandidate(
            id, ServerLinkType.SMB, "smb", authority.host, authority.port, authority.username, authority.domain,
        )
        is WebDavServer -> ServerLinkCandidate(
            id, ServerLinkType.WEBDAV, authority.protocol.scheme, authority.host, authority.port, authority.username,
            null,
        )
        else -> null
    }
