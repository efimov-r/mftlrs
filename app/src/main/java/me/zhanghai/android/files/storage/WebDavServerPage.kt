/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.webdav.client.AccessTokenAuthentication
import me.zhanghai.android.files.provider.webdav.client.Authentication
import me.zhanghai.android.files.provider.webdav.client.Authority
import me.zhanghai.android.files.provider.webdav.client.NoneAuthentication
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication
import me.zhanghai.android.files.provider.webdav.client.Protocol
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState

private const val KEY_ACCESS_TOKEN = "accessToken"

// Nextcloud: папка пользователя в WebDAV — /remote.php/dav/files/<имя>
private val NEXTCLOUD_FILES_PATH = Regex("""remote\.php/dav/files/([^/]+)""")

// WebDAV-сервер: добавление (storageId = null, со страницы «Добавить хранилище»; по ссылке из другого приложения — link;
// удалённый, на который вела папка, — template, он же заполняет поля) и параметры подключения (со страницы хранилища и
// с ошибки входа). Имя — только при добавлении
@Parcelize
internal data class WebDavServerPage(
    private val storageId: Long? = null,
    private val link: String? = null,
    private val template: WebDavServer? = null,
) : MftlrsPage {
    @Composable
    override fun title(): String =
        stringResource(
            if (storageId == null) R.string.storage_edit_webdav_server_title_add else R.string.storage_connection_settings
        )

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    override val isSheetDraggedByContent: Boolean
        get() = false

    @Composable
    override fun MftlrsPageScope.Content() {
        val server = storageId?.let { observeServer<WebDavServer>(it) ?: return }
        val form = rememberWebDavServerForm(server ?: template)
        val errors = rememberServerFormErrors()
        val isAdding = server == null

        ServerAddressPasteEffect(form.host, form::applyAddress)
        ServerLinkEffect(link, form::applyAddress)
        ServerFormContent(
            isAdding = isAdding,
            errors = errors,
            build = { form.build(server, it) },
            onSaved = serverFormOnSaved(link, template),
        ) {
            WebDavServerFields(form = form, errors = errors, isAdding = isAdding)
        }
    }
}

private enum class WebDavAuthenticationType {
    PASSWORD,
    ACCESS_TOKEN,
    NONE,
}

private class WebDavServerForm(
    val name: TextFieldState,
    val protocol: MutableState<Protocol>,
    val host: TextFieldState,
    val port: TextFieldState,
    val path: TextFieldState,
    val authenticationType: MutableState<WebDavAuthenticationType>,
    val username: TextFieldState,
    val password: TextFieldState,
    val accessToken: TextFieldState,
    val isPasswordVisible: MutableState<Boolean>,
) {
    fun defaultName(): String = serverFormDefaultName(host.text.toString(), path.text.toString())

    // Порт следует за протоколом, пока его не правили
    fun selectProtocol(newProtocol: Protocol) {
        followServerPort(port, protocol.value.defaultPort, newProtocol.defaultPort)
        protocol.value = newProtocol
    }

    // Адрес, вставленный или набранный целиком: https://, davs:// и webdavs:// — HTTPS, http://, dav:// и webdav:// —
    // HTTP; ссылка Nextcloud без пользователя — имя из пути /remote.php/dav/files/<имя>
    fun applyAddress(address: ServerAddress) {
        address.scheme
            ?.removePrefix("web")
            ?.let { scheme -> Protocol.entries.find { it.scheme == scheme || it.httpScheme == scheme } }
            ?.let { selectProtocol(it) }
        val addressUsername = address.username
            ?: address.path?.let { NEXTCLOUD_FILES_PATH.find(it)?.groupValues?.get(1) }
                ?.takeIf { username.text.isEmpty() }
        addressUsername?.let {
            authenticationType.value = WebDavAuthenticationType.PASSWORD
            username.setTextAndPlaceCursorAtEnd(it)
        }
        applyServerAddress(address, host, port, path, password)
    }

    // Сервер из полей; ошибка — в errors и null. Правка сохраняет id, имя и видимость
    fun build(server: WebDavServer?, errors: MutableMap<String, Int>): WebDavServer? {
        parseServerAddress(host.text.toString())?.let { applyAddress(it) }
        val host = parseServerHost(host.text.toString(), errors)
        val port = parseServerPort(port.text.toString(), protocol.value.defaultPort, errors)
        val authentication: Authentication? = when (authenticationType.value) {
            WebDavAuthenticationType.PASSWORD -> {
                requireServerField(
                    username.text.toString(), KEY_USERNAME, errors, R.string.storage_edit_server_username_error_empty,
                )
                PasswordAuthentication(password.text.toString())
            }
            WebDavAuthenticationType.ACCESS_TOKEN -> requireServerField(
                accessToken.text.toString(), KEY_ACCESS_TOKEN, errors,
                R.string.storage_edit_webdav_server_access_token_error_empty,
            )?.let { AccessTokenAuthentication(it) }
            WebDavAuthenticationType.NONE -> NoneAuthentication
        }
        if (host == null || port == null || authentication == null || errors.isNotEmpty()) return null

        val isPassword = authenticationType.value == WebDavAuthenticationType.PASSWORD
        val username = if (isPassword) username.text.toString() else ""
        val authority = Authority(protocol.value, host, port, username)
        val relativePath = normalizeServerPath(path.text.toString())
        val customName = if (server != null) {
            server.customName
        } else {
            serverCustomName(name.text.toString(), serverDefaultName(host, relativePath))
        }
        return WebDavServer(
            server?.id, customName, authority, authentication, relativePath, server?.isVisible ?: true,
            server?.isInSystemPicker ?: true,
        )
    }
}

@Composable
private fun rememberWebDavServerForm(server: WebDavServer?): WebDavServerForm {
    val authority = server?.authority
    val authentication = server?.authentication
    val protocol = authority?.protocol ?: Protocol.DAVS
    return WebDavServerForm(
        name = rememberMftlrsPageTextFieldState(KEY_NAME),
        protocol = rememberMftlrsPageState("protocol") { protocol },
        host = rememberMftlrsPageTextFieldState(KEY_HOST, authority?.host.orEmpty()),
        port = rememberMftlrsPageTextFieldState(KEY_PORT, (authority?.port ?: protocol.defaultPort).toString()),
        path = rememberMftlrsPageTextFieldState(KEY_PATH, serverPathFieldText(server?.relativePath.orEmpty())),
        authenticationType = rememberMftlrsPageState("authenticationType") {
            when (authentication) {
                is AccessTokenAuthentication -> WebDavAuthenticationType.ACCESS_TOKEN
                is NoneAuthentication -> WebDavAuthenticationType.NONE
                else -> WebDavAuthenticationType.PASSWORD
            }
        },
        username = rememberMftlrsPageTextFieldState(
            KEY_USERNAME, if (authentication is PasswordAuthentication) authority?.username.orEmpty() else "",
        ),
        password = rememberMftlrsPageTextFieldState(
            KEY_PASSWORD, (authentication as? PasswordAuthentication)?.password.orEmpty(),
        ),
        accessToken = rememberMftlrsPageTextFieldState(
            KEY_ACCESS_TOKEN, (authentication as? AccessTokenAuthentication)?.accessToken.orEmpty(),
        ),
        isPasswordVisible = rememberMftlrsPageState("passwordVisible") { false },
    )
}

@Composable
private fun WebDavServerFields(
    form: WebDavServerForm,
    errors: ServerFormErrors,
    isAdding: Boolean,
    isEnabled: Boolean = true,
) {
    if (isAdding) ServerNameField(form.name, errors, isEnabled, form::defaultName)
    val protocol = form.protocol.value
    val protocolLabels = stringArrayResource(R.array.storage_edit_webdav_server_protocol_entries)
    ServerFormSegments(
        label = stringResource(R.string.storage_edit_webdav_server_protocol),
        options = Protocol.entries,
        selected = protocol,
        optionLabel = { protocolLabels[it.ordinal] },
        onSelect = form::selectProtocol,
        isEnabled = isEnabled,
        // HTTP без TLS: пароль или токен и файлы идут открытым текстом (владелец, 2026-12-06)
        hint = if (protocol == Protocol.DAV) stringResource(R.string.storage_edit_webdav_server_cleartext_hint) else null,
        isWarning = true,
    )
    ServerHostPortRow(
        hostField = form.host,
        portField = form.port,
        defaultPort = protocol.defaultPort,
        errors = errors,
        isEnabled = isEnabled,
    )
    ServerPathField(
        state = form.path,
        errors = errors,
        isEnabled = isEnabled,
        hint = stringResource(R.string.storage_edit_webdav_server_path_hint, serverHintUsername(form.username)),
    )
    val authenticationType = form.authenticationType.value
    val authenticationLabels = stringArrayResource(R.array.storage_edit_webdav_server_authentication_type_entries)
    ServerFormSegments(
        label = stringResource(R.string.storage_edit_server_authentication),
        options = WebDavAuthenticationType.entries,
        selected = authenticationType,
        optionLabel = { authenticationLabels[it.ordinal] },
        onSelect = { form.authenticationType.value = it },
        isEnabled = isEnabled,
        hint = if (authenticationType == WebDavAuthenticationType.NONE) {
            stringResource(R.string.storage_edit_webdav_server_none_hint)
        } else {
            null
        },
    )
    when (authenticationType) {
        WebDavAuthenticationType.PASSWORD -> {
            ServerTextField(
                state = form.username,
                label = stringResource(R.string.storage_edit_server_username),
                errors = errors,
                key = KEY_USERNAME,
                isEnabled = isEnabled,
                keyboardType = KeyboardType.Text,
            )
            ServerPasswordField(
                state = form.password,
                label = stringResource(R.string.storage_edit_server_password),
                errors = errors,
                key = KEY_PASSWORD,
                isEnabled = isEnabled,
                isVisible = form.isPasswordVisible,
            )
        }
        WebDavAuthenticationType.ACCESS_TOKEN -> ServerPasswordField(
            state = form.accessToken,
            label = stringResource(R.string.storage_edit_webdav_server_access_token),
            errors = errors,
            key = KEY_ACCESS_TOKEN,
            isEnabled = isEnabled,
            isVisible = form.isPasswordVisible,
            hint = stringResource(R.string.storage_edit_webdav_server_access_token_hint),
        )
        WebDavAuthenticationType.NONE -> {}
    }
}

// Добавление с токеном: ошибка адреса и ошибка соединения
@PreviewLightDark
@Composable
private fun WebDavServerPageAddPreview() {
    ServerFormPreview(title = stringResource(R.string.storage_edit_webdav_server_title_add)) { errors ->
        WebDavServerFields(
            form = WebDavServerForm(
                name = rememberTextFieldState("cloud example/remote.php/dav/files/user"),
                protocol = remember { mutableStateOf(Protocol.DAVS) },
                host = rememberTextFieldState("cloud example"),
                port = rememberTextFieldState("443"),
                path = rememberTextFieldState("/remote.php/dav/files/user"),
                authenticationType = remember { mutableStateOf(WebDavAuthenticationType.ACCESS_TOKEN) },
                username = rememberTextFieldState(),
                password = rememberTextFieldState(),
                accessToken = rememberTextFieldState("token"),
                isPasswordVisible = remember { mutableStateOf(false) },
            ),
            errors = errors,
            isAdding = true,
            isEnabled = true,
        )
    }
}
