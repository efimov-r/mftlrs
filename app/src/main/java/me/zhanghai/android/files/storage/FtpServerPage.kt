/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.ftp.client.Authority
import me.zhanghai.android.files.provider.ftp.client.Mode
import me.zhanghai.android.files.provider.ftp.client.Protocol
import me.zhanghai.android.files.settings.Encodings
import me.zhanghai.android.files.ui.compose.MftlrsExpandableRow
import me.zhanghai.android.files.ui.compose.MftlrsNavigationRow
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// FTP-сервер: добавление (storageId = null, со страницы «Добавить хранилище»; по ссылке из другого приложения — link;
// удалённый, на который вела папка, — template, он же заполняет поля) и параметры подключения (со страницы хранилища и
// с ошибки входа). Имя — только при добавлении, потом — на странице хранилища. Режим и кодировка — в свёрнутом
// «Дополнительно»; кодировка — страница-список, выбор возвращается сюда
@Parcelize
internal data class FtpServerPage(
    private val storageId: Long? = null,
    private val link: String? = null,
    private val template: FtpServer? = null,
) : MftlrsPage {
    @Composable
    override fun title(): String =
        stringResource(
            if (storageId == null) R.string.storage_edit_ftp_server_title_add else R.string.storage_connection_settings
        )

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    override val isSheetDraggedByContent: Boolean
        get() = false

    @Composable
    override fun MftlrsPageScope.Content() {
        val server = storageId?.let { observeServer<FtpServer>(it) ?: return }
        val form = rememberFtpServerForm(server ?: template)
        val errors = rememberServerFormErrors()
        val isAdding = server == null

        PageResultEffect { form.encoding.value = it as String }
        ServerAddressPasteEffect(form.host, form::applyAddress)
        ServerLinkEffect(link, form::applyAddress)
        ServerFormContent(
            isAdding = isAdding,
            errors = errors,
            build = { form.build(server, it) },
            onSaved = serverFormOnSaved(link, template),
        ) {
            FtpServerFields(
                form = form,
                errors = errors,
                isAdding = isAdding,
                onEncodingClick = { open(FtpEncodingPage(form.encoding.value)) },
            )
        }
    }
}

// Поля формы — в хранилище записи: переживают смену ширины окна и уход на страницу кодировки
private class FtpServerForm(
    val name: TextFieldState,
    val protocol: MutableState<Protocol>,
    val host: TextFieldState,
    val port: TextFieldState,
    val path: TextFieldState,
    val isAnonymous: MutableState<Boolean>,
    val username: TextFieldState,
    val password: TextFieldState,
    val isPasswordVisible: MutableState<Boolean>,
    val isAdvancedExpanded: MutableState<Boolean>,
    val mode: MutableState<Mode>,
    val encoding: MutableState<String>,
) {
    fun defaultName(): String = serverFormDefaultName(host.text.toString(), path.text.toString())

    // Порт следует за протоколом, пока его не правили
    fun selectProtocol(newProtocol: Protocol) {
        followServerPort(port, protocol.value.defaultPort, newProtocol.defaultPort)
        protocol.value = newProtocol
    }

    // Адрес, вставленный или набранный целиком: ftp://, ftps://, ftpes:// — протокол; пользователь anonymous — вход
    // «Анонимно»
    fun applyAddress(address: ServerAddress) {
        address.scheme?.let { scheme -> Protocol.entries.find { it.scheme == scheme } }?.let { selectProtocol(it) }
        address.username?.let {
            isAnonymous.value = it == Authority.ANONYMOUS_USERNAME
            if (!isAnonymous.value) username.setTextAndPlaceCursorAtEnd(it)
        }
        applyServerAddress(address, host, port, path, password.takeUnless { isAnonymous.value })
    }

    // Сервер из полей; ошибка — в errors и null. Правка сохраняет id, имя и видимость
    fun build(server: FtpServer?, errors: MutableMap<String, Int>): FtpServer? {
        parseServerAddress(host.text.toString())?.let { applyAddress(it) }
        val host = parseServerHost(host.text.toString(), errors)
        val port = parseServerPort(port.text.toString(), protocol.value.defaultPort, errors)
        if (!isAnonymous.value) {
            requireServerField(
                username.text.toString(), KEY_USERNAME, errors, R.string.storage_edit_server_username_error_empty,
            )
        }
        if (host == null || port == null || errors.isNotEmpty()) return null

        val username = if (isAnonymous.value) Authority.ANONYMOUS_USERNAME else username.text.toString()
        val password = if (isAnonymous.value) Authority.ANONYMOUS_PASSWORD else password.text.toString()
        val authority = Authority(protocol.value, host, port, username, mode.value, encoding.value)
        val relativePath = normalizeServerPath(path.text.toString())
        val customName = if (server != null) {
            server.customName
        } else {
            serverCustomName(name.text.toString(), serverDefaultName(host, relativePath))
        }
        return FtpServer(
            server?.id, customName, authority, password, relativePath, server?.isVisible ?: true,
            server?.isInSystemPicker ?: true,
        )
    }
}

@Composable
private fun rememberFtpServerForm(server: FtpServer?): FtpServerForm {
    val authority = server?.authority
    val isAnonymous = server != null && server.authority.username == Authority.ANONYMOUS_USERNAME &&
        server.password == Authority.ANONYMOUS_PASSWORD
    val protocol = authority?.protocol ?: Protocol.FTP
    return FtpServerForm(
        name = rememberMftlrsPageTextFieldState(KEY_NAME),
        protocol = rememberMftlrsPageState("protocol") { protocol },
        host = rememberMftlrsPageTextFieldState(KEY_HOST, authority?.host.orEmpty()),
        port = rememberMftlrsPageTextFieldState(KEY_PORT, (authority?.port ?: protocol.defaultPort).toString()),
        path = rememberMftlrsPageTextFieldState(KEY_PATH, serverPathFieldText(server?.relativePath.orEmpty())),
        isAnonymous = rememberMftlrsPageState("anonymous") { isAnonymous },
        username = rememberMftlrsPageTextFieldState(
            KEY_USERNAME, if (isAnonymous) "" else authority?.username.orEmpty(),
        ),
        password = rememberMftlrsPageTextFieldState(KEY_PASSWORD, if (isAnonymous) "" else server?.password.orEmpty()),
        isPasswordVisible = rememberMftlrsPageState("passwordVisible") { false },
        isAdvancedExpanded = rememberMftlrsPageState("advanced") { false },
        mode = rememberMftlrsPageState("mode") { authority?.mode ?: Authority.DEFAULT_MODE },
        encoding = rememberMftlrsPageState("encoding") { authority?.encoding ?: Authority.DEFAULT_ENCODING },
    )
}

@Composable
private fun FtpServerFields(
    form: FtpServerForm,
    errors: ServerFormErrors,
    isAdding: Boolean,
    isEnabled: Boolean = true,
    onEncodingClick: () -> Unit,
) {
    if (isAdding) ServerNameField(form.name, errors, isEnabled, form::defaultName)
    val protocol = form.protocol.value
    val protocolLabels = stringArrayResource(R.array.storage_edit_ftp_server_protocol_entries)
    ServerFormSegments(
        label = stringResource(R.string.storage_edit_ftp_server_protocol),
        options = Protocol.entries,
        selected = protocol,
        optionLabel = { protocolLabels[it.ordinal] },
        onSelect = form::selectProtocol,
        isEnabled = isEnabled,
        // FTP без TLS: пароль и файлы идут открытым текстом (владелец, 2026-12-06)
        hint = if (protocol == Protocol.FTP) stringResource(R.string.storage_edit_ftp_server_cleartext_hint) else null,
        isWarning = true,
    )
    ServerHostPortRow(
        hostField = form.host,
        portField = form.port,
        defaultPort = protocol.defaultPort,
        errors = errors,
        isEnabled = isEnabled,
    )
    ServerPathField(form.path, errors, isEnabled)
    val authenticationLabels = stringArrayResource(R.array.storage_edit_ftp_server_authentication_type_entries)
    ServerFormSegments(
        label = stringResource(R.string.storage_edit_server_authentication),
        options = listOf(false, true),
        selected = form.isAnonymous.value,
        optionLabel = { authenticationLabels[if (it) 1 else 0] },
        onSelect = { form.isAnonymous.value = it },
        isEnabled = isEnabled,
        hint = if (form.isAnonymous.value) stringResource(R.string.storage_edit_ftp_server_anonymous_hint) else null,
    )
    if (!form.isAnonymous.value) {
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
    FtpAdvancedSection(form = form, isEnabled = isEnabled, onEncodingClick = onEncodingClick)
}

// «Дополнительно» — режим и кодировка; свёрнуто, в заголовке — текущие («Пассивный · UTF-8»)
@Composable
private fun FtpAdvancedSection(form: FtpServerForm, isEnabled: Boolean, onEncodingClick: () -> Unit) {
    val modeLabels = stringArrayResource(R.array.storage_edit_ftp_server_mode_entries)
    val encoding = form.encoding.value
    val encodingName = remember(encoding) { Encodings.displayName(encoding) }
    Column { // в столбце формы с промежутками свёрнутое содержимое не добавит лишнего промежутка
        MftlrsExpandableRow(
            title = stringResource(R.string.storage_edit_ftp_server_advanced),
            supportingText = "${modeLabels[form.mode.value.ordinal]} · $encodingName",
            isExpanded = form.isAdvancedExpanded.value,
            onExpandedChange = { form.isAdvancedExpanded.value = it },
            isNested = false, // сегменты режима рядом с чертой выглядят плохо (владелец, 2026-12-06)
        ) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                ServerFormSegments(
                    label = stringResource(R.string.storage_edit_ftp_server_mode),
                    options = Mode.entries,
                    selected = form.mode.value,
                    optionLabel = { modeLabels[it.ordinal] },
                    onSelect = { form.mode.value = it },
                    isEnabled = isEnabled,
                    hint = stringResource(R.string.storage_edit_ftp_server_mode_hint),
                )
                MftlrsNavigationRow(
                    text = stringResource(R.string.storage_edit_ftp_server_encoding),
                    supportingText = encodingName,
                    onClick = { if (isEnabled) onEncodingClick() },
                )
                ServerHint(
                    text = stringResource(R.string.storage_edit_ftp_server_encoding_hint),
                    modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING),
                )
            }
        }
    }
}

// Добавление: ошибка адреса и ошибка соединения
@PreviewLightDark
@Composable
private fun FtpServerPageAddPreview() {
    ServerFormPreview(title = stringResource(R.string.storage_edit_ftp_server_title_add)) { errors ->
        FtpServerFields(
            form = FtpServerForm(
                name = rememberTextFieldState("nas local"),
                protocol = remember { mutableStateOf(Protocol.FTP) },
                host = rememberTextFieldState("nas local"),
                port = rememberTextFieldState("21"),
                path = rememberTextFieldState("/"),
                isAnonymous = remember { mutableStateOf(false) },
                username = rememberTextFieldState("user"),
                password = rememberTextFieldState("secret"),
                isPasswordVisible = remember { mutableStateOf(false) },
                isAdvancedExpanded = remember { mutableStateOf(true) },
                mode = remember { mutableStateOf(Mode.PASSIVE) },
                encoding = remember { mutableStateOf("UTF-8") },
            ),
            errors = errors,
            isAdding = true,
            isEnabled = true,
            onEncodingClick = {},
        )
    }
}
