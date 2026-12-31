/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java8.nio.file.Path
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.archive.outermostFile
import me.zhanghai.android.files.provider.ftp.FtpPath
import me.zhanghai.android.files.provider.sftp.SftpPath
import me.zhanghai.android.files.provider.smb.SmbPath
import me.zhanghai.android.files.provider.webdav.WebDavPath
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.provider.ftp.client.Authority as FtpAuthority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication as SftpPasswordAuthentication
import me.zhanghai.android.files.provider.webdav.client.NoneAuthentication as WebDavNoneAuthentication
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication as WebDavPasswordAuthentication

// Сервер, на котором папка, и его хранилище: чем помочь, когда вместо списка ошибка входа или сервера больше нет в
// хранилищах, и куда перейти, когда ему сменили адрес или логин

// Authority клиента, как у serverAuthority(storage); папка в архиве — по файлу архива. Не на сервере — null
internal val Path.serverAuthorityOrNull: Any?
    get() = when (val file = outermostFile) {
        is FtpPath -> file.authority
        is SftpPath -> file.authority
        is SmbPath -> file.authority
        is WebDavPath -> file.authority
        else -> null
    }

// Первое подходящее — вход на сервер клиенты берут из него же (*ServerAuthenticator)
private fun List<Storage>.findServer(authority: Any): Storage? = find { serverAuthority(it) == authority }

// Параметры подключения сервера, на котором папка; среди хранилищ его нет — форма добавления с его адресом и этой
// папкой. Не на сервере — null
internal fun Path.serverFormPage(storages: List<Storage>): MftlrsPage? {
    val authority = serverAuthorityOrNull ?: return null
    val server = storages.findServer(authority)
    if (server != null) return connectionSettingsPage(server)
    return when (val template = removedServer()) {
        is FtpServer -> FtpServerPage(template = template)
        is SftpServer -> SftpServerPage(template = template)
        is SmbServer -> SmbServerPage(template = template)
        is WebDavServer -> WebDavServerPage(template = template)
        else -> null
    }
}

// Удалённый сервер, каким его видно по пути папки: пароля, ключа и токена путь не знает. Папка в архиве — та, где архив
private fun Path.removedServer(): Storage? {
    val file = outermostFile
    val directory = if (isArchivePath) file.parent ?: file else file
    val relativePath = directory.relativeServerPath
    return when (directory) {
        is FtpPath -> {
            val authority = directory.authority
            val isAnonymous = authority.username == FtpAuthority.ANONYMOUS_USERNAME
            FtpServer(null, null, authority, if (isAnonymous) FtpAuthority.ANONYMOUS_PASSWORD else "", relativePath)
        }
        is SftpPath -> SftpServer(null, null, directory.authority, SftpPasswordAuthentication(""), relativePath)
        is SmbPath -> SmbServer(null, null, directory.authority, "", relativePath)
        is WebDavPath -> {
            // Без имени — токен или вход не нужен: по пути не узнать, что из двух
            val authentication = if (directory.authority.username.isEmpty()) {
                WebDavNoneAuthentication
            } else {
                WebDavPasswordAuthentication("")
            }
            WebDavServer(null, null, directory.authority, authentication, relativePath)
        }
        else -> null
    }
}

private val Path.relativeServerPath: String
    get() = toString().trim('/')

// Что стало с сервером папки, когда список хранилищ сменился
internal sealed interface ServerChange {
    data object None : ServerChange

    // Другой пароль, ключ или токен; сервер добавили снова или удалили — ответ может быть другим
    data object Login : ServerChange

    // Другой адрес или логин: папки на прежнем больше не открыть
    data class Address(val server: Storage) : ServerChange
}

internal fun serverChange(authority: Any, previous: List<Storage>, current: List<Storage>): ServerChange {
    val oldServer = previous.findServer(authority)
    val newServer = current.findServer(authority)
    if (oldServer != null && newServer == null) {
        val server = current.find { it.id == oldServer.id }
        if (server != null) return ServerChange.Address(server)
    }
    return if (oldServer?.login == newServer?.login) ServerChange.None else ServerChange.Login
}

private val Storage.login: Any?
    get() = when (this) {
        is FtpServer -> password
        is SftpServer -> authentication
        is SmbServer -> password
        is WebDavServer -> authentication
        else -> null
    }

// Та же папка на другом сервере; путь не на сервере oldAuthority — как есть
internal fun Path.onServer(oldAuthority: Any, server: Storage): Path {
    if (serverAuthorityOrNull != oldAuthority) return this
    val rootPath = if (isArchivePath) {
        archiveFile.onServer(oldAuthority, server).createArchiveRootPath()
    } else {
        server.serverRootPath() ?: return this
    }
    return rootPath.resolve(relativeServerPath)
}
