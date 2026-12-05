/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale

// Логика полей формы сервера без Android: адрес, вставленный целиком, путь на сервере, имя по умолчанию

// Части адреса, вставленного в поле «Адрес сервера» целиком: ссылка (smb://user@nas:445/Photos,
// https://cloud.example.com/remote.php/dav/files/user), путь Windows (\\nas\Photos), «user@host», «host:port»,
// «host/папка». Частей, которых в тексте нет, — null
internal data class ServerAddress(
    val scheme: String?, // строчными
    val username: String?,
    val password: String?,
    val host: String,
    val port: Int?,
    val path: String?, // с «/» в начале
)

// null — в тексте только адрес (или пусто): раскладывать нечего. Порт вне 1–65535 или не число — не порт, остаётся в
// адресе (поле покажет ошибку). Имя пользователя, пароль и путь — с раскодированными %XX
internal fun parseServerAddress(text: String): ServerAddress? {
    val trimmed = text.trim()
    var rest = trimmed
    var scheme: String? = null
    if (rest.startsWith("\\\\")) {
        rest = rest.substring(2).replace('\\', '/')
    } else {
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd > 0 && rest.substring(0, schemeEnd).all { it.isLetterOrDigit() || it in "+-." }) {
            scheme = rest.substring(0, schemeEnd).lowercase(Locale.ROOT)
            rest = rest.substring(schemeEnd + 3)
        }
    }
    rest = rest.substringBefore('?').substringBefore('#')
    val authority = rest.substringBefore('/')
    val path = if ('/' in rest) "/" + rest.substringAfter('/') else null
    val userInfo = if ('@' in authority) authority.substringBeforeLast('@') else null
    var host = authority.substringAfterLast('@')
    var port: Int? = null
    val portSeparator = when {
        host.startsWith('[') -> host.indexOf("]:").takeIf { it >= 0 }?.plus(1)
        host.count { it == ':' } == 1 -> host.indexOf(':')
        else -> null // без порта или IPv6 без скобок
    }
    if (portSeparator != null) {
        val portText = host.substring(portSeparator + 1)
        val parsedPort = portText.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()
            ?.takeIf { it in 1..65535 }
        if (parsedPort != null) {
            port = parsedPort
            host = host.substring(0, portSeparator)
        }
    }
    if (host.isEmpty() || host == trimmed) return null
    return ServerAddress(
        scheme = scheme,
        username = userInfo?.substringBefore(':')?.let(::decodePercent)?.takeIf { it.isNotEmpty() },
        password = userInfo?.takeIf { ':' in it }?.substringAfter(':')?.let(::decodePercent),
        host = host,
        port = port,
        path = path?.let(::decodePercent),
    )
}

// Путь из поля «Путь на сервере» — для хранения: без «/» по краям; «/» и пусто — корень, ""
internal fun normalizeServerPath(text: String): String = text.trim().trim('/')

// Текст поля «Путь на сервере» для сохранённого пути
internal fun serverPathFieldText(relativePath: String): String = "/$relativePath"

// Имя сервера по умолчанию — адрес и папка, без пользователя и порта: «nas.local/Photos»
internal fun serverDefaultName(host: String, relativePath: String): String =
    if (relativePath.isNotEmpty()) "$host/$relativePath" else host

// Имя по умолчанию из полей формы — как у добавленного сервера: IPv6 в скобках. В поле адреса набрана ссылка (её
// раскладывает только кнопка) — адрес и путь из неё. Адреса ещё нет — пусто
internal fun serverFormDefaultName(hostText: String, pathText: String): String {
    val address = parseServerAddress(hostText)
    val host = (address?.host ?: hostText.trim()).ifEmpty { return "" }
    val canonicalHost = if (host.all { it.isIpv6Char() }) URI::class.canonicalizeHost(host) else host
    return serverDefaultName(canonicalHost, normalizeServerPath(address?.path ?: pathText))
}

private fun Char.isIpv6Char(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F' || this in ":.%"

// Имя в поле «Имя сервера» при смене адреса или пути: пока его не правили (совпадает с прежним именем по умолчанию)
// или стёрли — новое имя по умолчанию
internal fun followServerName(name: String, oldDefaultName: String, newDefaultName: String): String =
    if (name == oldDefaultName || name.isEmpty()) newDefaultName else name

// %XX — байты UTF-8; «+» остаётся «+» (это путь, а не запрос)
private fun decodePercent(text: String): String {
    if ('%' !in text) return text
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < text.length) {
        val high = if (text[i] == '%' && i + 2 < text.length) Character.digit(text[i + 1], 16) else -1
        val low = if (high >= 0) Character.digit(text[i + 2], 16) else -1
        if (low >= 0) {
            bytes.write(high * 16 + low)
            i += 3
        } else {
            val end = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) i + 2 else i + 1
            bytes.write(text.substring(i, end).toByteArray(Charsets.UTF_8))
            i = end
        }
    }
    return bytes.toString(Charsets.UTF_8.name())
}
