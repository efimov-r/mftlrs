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
import com.hierynomus.smbj.auth.AuthenticationContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.smb.client.Authority
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.util.takeIfNotEmpty

private const val KEY_DOMAIN = "domain"

// SMB-сервер: добавление (storageId = null; со страницы поиска SMB — с найденным хостом и портом или вручную; по ссылке
// из другого приложения — link; удалённый, на который вела папка, — template, он же заполняет поля) и параметры
// подключения (со страницы хранилища и с ошибки входа). Имя — только при добавлении
@Parcelize
internal data class SmbServerPage(
    private val storageId: Long? = null,
    private val host: String? = null,
    private val port: Int? = null, // null — порт по умолчанию
    private val link: String? = null,
    private val template: SmbServer? = null,
) : MftlrsPage {
    @Composable
    override fun title(): String =
        stringResource(
            if (storageId == null) R.string.storage_edit_smb_server_title_add else R.string.storage_connection_settings
        )

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    override val isSheetDraggedByContent: Boolean
        get() = false

    @Composable
    override fun MftlrsPageScope.Content() {
        val server = storageId?.let { observeServer<SmbServer>(it) ?: return }
        val form = rememberSmbServerForm(server ?: template, host, port)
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
            SmbServerFields(form = form, errors = errors, isAdding = isAdding)
        }
    }
}

// Гость и анонимно — готовые имя, домен и пароль smbj
private enum class SmbAuthenticationType(val context: AuthenticationContext?) {
    PASSWORD(null),
    GUEST(AuthenticationContext.guest()),
    ANONYMOUS(AuthenticationContext.anonymous());

    fun matches(authority: Authority, password: String): Boolean =
        context != null && authority.username == context.username && authority.domain == context.domain &&
            password == context.password.concatToString()
}

private class SmbServerForm(
    val name: TextFieldState,
    val host: TextFieldState,
    val port: TextFieldState,
    val path: TextFieldState,
    val authenticationType: MutableState<SmbAuthenticationType>,
    val username: TextFieldState,
    val password: TextFieldState,
    val domain: TextFieldState,
    val isPasswordVisible: MutableState<Boolean>,
) {
    fun defaultName(): String = serverFormDefaultName(host.text.toString(), path.text.toString())

    // Адрес, вставленный или набранный целиком: smb://ДОМЕН;user@nas/Photos, \\nas\Photos. Пользователь — вход по
    // паролю, домен — из «ДОМЕН;user» или «ДОМЕН\user»
    fun applyAddress(address: ServerAddress) {
        address.username?.let { fullUsername ->
            val (domainText, usernameText) = splitSmbUsername(fullUsername)
            authenticationType.value = SmbAuthenticationType.PASSWORD
            username.setTextAndPlaceCursorAtEnd(usernameText)
            domainText?.let { domain.setTextAndPlaceCursorAtEnd(it) }
        }
        applyServerAddress(address, host, port, path, password)
    }

    // Сервер из полей; ошибка — в errors и null. Правка сохраняет id, имя и видимость
    fun build(server: SmbServer?, errors: MutableMap<String, Int>): SmbServer? {
        parseServerAddress(host.text.toString())?.let { applyAddress(it) }
        val host = parseServerHost(host.text.toString(), errors)
        val port = parseServerPort(port.text.toString(), Authority.DEFAULT_PORT, errors)
        val context = authenticationType.value.context
        if (context == null) {
            requireServerField(
                username.text.toString(), KEY_USERNAME, errors, R.string.storage_edit_server_username_error_empty,
            )
        }
        if (host == null || port == null || errors.isNotEmpty()) return null

        val authority = if (context != null) {
            Authority(host, port, context.username, context.domain)
        } else {
            Authority(host, port, username.text.toString(), domain.text.toString().trim().takeIfNotEmpty())
        }
        val password = context?.password?.concatToString() ?: password.text.toString()
        val relativePath = normalizeServerPath(path.text.toString())
        val customName = if (server != null) {
            server.customName
        } else {
            serverCustomName(name.text.toString(), serverDefaultName(host, relativePath))
        }
        return SmbServer(
            server?.id, customName, authority, password, relativePath, server?.isVisible ?: true,
            server?.isInSystemPicker ?: true,
        )
    }
}

@Composable
private fun rememberSmbServerForm(server: SmbServer?, host: String?, port: Int?): SmbServerForm {
    val authority = server?.authority
    val type = server?.let { s -> SmbAuthenticationType.entries.firstOrNull { it.matches(s.authority, s.password) } }
        ?: SmbAuthenticationType.PASSWORD
    val isPassword = type == SmbAuthenticationType.PASSWORD
    val name = if (server == null && host != null) serverFormDefaultName(host, "") else "" // найденный в сети — сразу
    return SmbServerForm(
        name = rememberMftlrsPageTextFieldState(KEY_NAME, name),
        host = rememberMftlrsPageTextFieldState(KEY_HOST, authority?.host ?: host.orEmpty()),
        port = rememberMftlrsPageTextFieldState(
            KEY_PORT,
            (authority?.port ?: port ?: Authority.DEFAULT_PORT).toString(),
        ),
        path = rememberMftlrsPageTextFieldState(KEY_PATH, serverPathFieldText(server?.relativePath.orEmpty())),
        authenticationType = rememberMftlrsPageState("authenticationType") { type },
        username = rememberMftlrsPageTextFieldState(
            KEY_USERNAME, if (isPassword) authority?.username.orEmpty() else "",
        ),
        password = rememberMftlrsPageTextFieldState(KEY_PASSWORD, if (isPassword) server?.password.orEmpty() else ""),
        domain = rememberMftlrsPageTextFieldState(KEY_DOMAIN, if (isPassword) authority?.domain.orEmpty() else ""),
        isPasswordVisible = rememberMftlrsPageState("passwordVisible") { false },
    )
}

@Composable
private fun SmbServerFields(
    form: SmbServerForm,
    errors: ServerFormErrors,
    isAdding: Boolean,
    isEnabled: Boolean = true,
) {
    if (isAdding) ServerNameField(form.name, errors, isEnabled, form::defaultName)
    ServerHostPortRow(
        hostField = form.host,
        portField = form.port,
        defaultPort = Authority.DEFAULT_PORT,
        errors = errors,
        isEnabled = isEnabled,
    )
    ServerPathField(form.path, errors, isEnabled)
    val authenticationType = form.authenticationType.value
    val authenticationLabels = stringArrayResource(R.array.storage_edit_smb_server_authentication_type_entries)
    ServerFormSegments(
        label = stringResource(R.string.storage_edit_server_authentication),
        options = SmbAuthenticationType.entries,
        selected = authenticationType,
        optionLabel = { authenticationLabels[it.ordinal] },
        onSelect = { form.authenticationType.value = it },
        isEnabled = isEnabled,
        hint = when (authenticationType) {
            SmbAuthenticationType.PASSWORD -> null
            SmbAuthenticationType.GUEST -> stringResource(R.string.storage_edit_smb_server_guest_hint)
            SmbAuthenticationType.ANONYMOUS -> stringResource(R.string.storage_edit_smb_server_anonymous_hint)
        },
    )
    if (authenticationType == SmbAuthenticationType.PASSWORD) {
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
        // Домен нужен редко — после пароля
        ServerTextField(
            state = form.domain,
            label = stringResource(R.string.storage_edit_smb_server_domain),
            errors = errors,
            key = KEY_DOMAIN,
            isEnabled = isEnabled,
            hint = stringResource(R.string.storage_edit_smb_server_domain_hint),
        )
    }
}

// Добавление: найденный в сети хост, вход по паролю, ошибка адреса и ошибка соединения
@PreviewLightDark
@Composable
private fun SmbServerPageAddPreview() {
    ServerFormPreview(title = stringResource(R.string.storage_edit_smb_server_title_add)) { errors ->
        SmbServerFields(
            form = SmbServerForm(
                name = rememberTextFieldState("NAS LOCAL/share"),
                host = rememberTextFieldState("NAS LOCAL"),
                port = rememberTextFieldState("445"),
                path = rememberTextFieldState("/share"),
                authenticationType = remember { mutableStateOf(SmbAuthenticationType.PASSWORD) },
                username = rememberTextFieldState("user"),
                password = rememberTextFieldState("secret"),
                domain = rememberTextFieldState(),
                isPasswordVisible = remember { mutableStateOf(false) },
            ),
            errors = errors,
            isAdding = true,
            isEnabled = true,
        )
    }
}
