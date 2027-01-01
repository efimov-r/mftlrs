/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hierynomus.sshj.common.KeyDecryptionFailedException
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.sftp.client.Authentication
import me.zhanghai.android.files.provider.sftp.client.Authority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication
import me.zhanghai.android.files.provider.sftp.client.PublicKeyAuthentication
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.takeIfNotEmpty

private val log = Logger("Storage")

private const val KEY_PRIVATE_KEY = "privateKey"
private const val KEY_PRIVATE_KEY_PASSWORD = "privateKeyPassword"
private const val PRIVATE_KEY_MIN_LINES = 3
private const val PRIVATE_KEY_MAX_LINES = 6

// SFTP-сервер: добавление (storageId = null, со страницы «Добавить хранилище»; по ссылке из другого приложения — link;
// удалённый, на который вела папка, — template, он же заполняет поля) и параметры подключения (со страницы хранилища и
// с ошибки входа). Имя — только при добавлении. Закрытый ключ — вставить в поле или прочитать из файла (значок у поля)
@Parcelize
internal data class SftpServerPage(
    private val storageId: Long? = null,
    private val link: String? = null,
    private val template: SftpServer? = null,
) : MftlrsPage {
    @Composable
    override fun title(): String =
        stringResource(
            if (storageId == null) R.string.storage_edit_sftp_server_title_add else R.string.storage_connection_settings
        )

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    override val isSheetDraggedByContent: Boolean
        get() = false

    @Composable
    override fun MftlrsPageScope.Content() {
        val server = storageId?.let { observeServer<SftpServer>(it) ?: return }
        val form = rememberSftpServerForm(server ?: template)
        val privateKey = viewModel { SftpPrivateKeyViewModel() }
        val privateKeyState by privateKey.state.collectAsState()
        val errors = rememberServerFormErrors()
        val isAdding = server == null
        val context = LocalContext.current
        val openPrivateKeyFile = rememberLauncherForActivityResult(FileListActivity.OpenFileContract()) { file ->
            file?.let { privateKey.read(it) }
        }

        LaunchedEffect(privateKeyState) {
            val text = privateKeyState.text
            when {
                text != null -> form.privateKey.setTextAndPlaceCursorAtEnd(text)
                privateKeyState.isError ->
                    errors.put(KEY_PRIVATE_KEY, R.string.storage_edit_sftp_server_private_key_error_read)
                else -> return@LaunchedEffect
            }
            privateKey.consume()
        }
        ServerAddressPasteEffect(form.host, form::applyAddress)
        ServerLinkEffect(link, form::applyAddress)
        ServerFormContent(
            isAdding = isAdding,
            errors = errors,
            build = { form.build(server, it) },
            onSaved = serverFormOnSaved(link, template),
        ) {
            SftpServerFields(
                form = form,
                errors = errors,
                isAdding = isAdding,
                isPrivateKeyReading = privateKeyState.isReading,
                onOpenPrivateKeyFile = { openPrivateKeyFile.launchSafe(listOf(MimeType.ANY), context) },
            )
        }
    }
}

private class SftpServerForm(
    val name: TextFieldState,
    val host: TextFieldState,
    val port: TextFieldState,
    val path: TextFieldState,
    val username: TextFieldState,
    val isPublicKey: MutableState<Boolean>,
    val password: TextFieldState,
    val privateKey: TextFieldState,
    val privateKeyPassword: TextFieldState,
    val isPasswordVisible: MutableState<Boolean>,
) {
    fun defaultName(): String = serverFormDefaultName(host.text.toString(), path.text.toString())

    // Адрес, вставленный или набранный целиком: sftp://user@nas:2222/home/user
    fun applyAddress(address: ServerAddress) {
        address.username?.let { username.setTextAndPlaceCursorAtEnd(it) }
        applyServerAddress(address, host, port, path, password.takeUnless { isPublicKey.value })
    }

    // Сервер из полей; ошибка — в errors и null. Ключ проверяется сразу: не читается или не тот пароль — ошибка у
    // своего поля. Правка сохраняет id, имя и видимость
    fun build(server: SftpServer?, errors: MutableMap<String, Int>): SftpServer? {
        parseServerAddress(host.text.toString())?.let { applyAddress(it) }
        val host = parseServerHost(host.text.toString(), errors)
        val port = parseServerPort(port.text.toString(), Authority.DEFAULT_PORT, errors)
        requireServerField(
            username.text.toString(), KEY_USERNAME, errors, R.string.storage_edit_server_username_error_empty,
        )
        val authentication: Authentication? = if (isPublicKey.value) {
            publicKeyAuthentication(errors)
        } else {
            PasswordAuthentication(password.text.toString())
        }
        if (host == null || port == null || authentication == null || errors.isNotEmpty()) return null

        val authority = Authority(host, port, username.text.toString())
        val relativePath = normalizeServerPath(path.text.toString())
        val customName = if (server != null) {
            server.customName
        } else {
            serverCustomName(name.text.toString(), serverDefaultName(host, relativePath))
        }
        return SftpServer(
            server?.id, customName, authority, authentication, relativePath, server?.isVisible ?: true,
            server?.isInSystemPicker ?: true,
        )
    }

    private fun publicKeyAuthentication(errors: MutableMap<String, Int>): PublicKeyAuthentication? {
        val key = requireServerField(
            privateKey.text.toString(), KEY_PRIVATE_KEY, errors, R.string.storage_edit_sftp_server_private_key_error_empty,
        ) ?: return null
        val keyPassword = privateKeyPassword.text.toString().takeIfNotEmpty()
        val exception = PublicKeyAuthentication.validate(key, keyPassword)
            ?: return PublicKeyAuthentication(key, keyPassword)
        log.d(exception) { "Закрытый ключ SFTP не принят" }
        if (exception is KeyDecryptionFailedException) {
            errors[KEY_PRIVATE_KEY_PASSWORD] = R.string.storage_edit_sftp_server_private_key_password_error_invalid
        } else {
            errors[KEY_PRIVATE_KEY] = R.string.storage_edit_sftp_server_private_key_error_invalid
        }
        return null
    }
}

@Composable
private fun rememberSftpServerForm(server: SftpServer?): SftpServerForm {
    val authority = server?.authority
    val authentication = server?.authentication
    val publicKey = authentication as? PublicKeyAuthentication
    return SftpServerForm(
        name = rememberMftlrsPageTextFieldState(KEY_NAME),
        host = rememberMftlrsPageTextFieldState(KEY_HOST, authority?.host.orEmpty()),
        port = rememberMftlrsPageTextFieldState(KEY_PORT, (authority?.port ?: Authority.DEFAULT_PORT).toString()),
        path = rememberMftlrsPageTextFieldState(KEY_PATH, serverPathFieldText(server?.relativePath.orEmpty())),
        username = rememberMftlrsPageTextFieldState(KEY_USERNAME, authority?.username.orEmpty()),
        isPublicKey = rememberMftlrsPageState("publicKey") { publicKey != null },
        password = rememberMftlrsPageTextFieldState(
            KEY_PASSWORD, (authentication as? PasswordAuthentication)?.password.orEmpty(),
        ),
        privateKey = rememberMftlrsPageTextFieldState(KEY_PRIVATE_KEY, publicKey?.privateKey.orEmpty()),
        privateKeyPassword = rememberMftlrsPageTextFieldState(
            KEY_PRIVATE_KEY_PASSWORD, publicKey?.privateKeyPassword.orEmpty(),
        ),
        isPasswordVisible = rememberMftlrsPageState("passwordVisible") { false },
    )
}

@Composable
private fun SftpServerFields(
    form: SftpServerForm,
    errors: ServerFormErrors,
    isAdding: Boolean,
    isEnabled: Boolean = true,
    isPrivateKeyReading: Boolean,
    onOpenPrivateKeyFile: () -> Unit,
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
    ServerTextField(
        state = form.username,
        label = stringResource(R.string.storage_edit_server_username),
        errors = errors,
        key = KEY_USERNAME,
        isEnabled = isEnabled,
        keyboardType = KeyboardType.Text,
    )
    val authenticationLabels = stringArrayResource(R.array.storage_edit_sftp_server_authentication_type_entries)
    ServerFormSegments(
        label = stringResource(R.string.storage_edit_server_authentication),
        options = listOf(false, true),
        selected = form.isPublicKey.value,
        optionLabel = { authenticationLabels[if (it) 1 else 0] },
        onSelect = { form.isPublicKey.value = it },
        isEnabled = isEnabled,
    )
    if (form.isPublicKey.value) {
        PrivateKeyField(
            state = form.privateKey,
            errors = errors,
            isEnabled = isEnabled && !isPrivateKeyReading,
            isReading = isPrivateKeyReading,
            onOpenFile = onOpenPrivateKeyFile,
        )
        ServerPasswordField(
            state = form.privateKeyPassword,
            label = stringResource(R.string.storage_edit_sftp_server_private_key_password),
            errors = errors,
            key = KEY_PRIVATE_KEY_PASSWORD,
            isEnabled = isEnabled,
            isVisible = form.isPasswordVisible,
            hint = stringResource(R.string.storage_edit_sftp_server_private_key_password_hint),
        )
    } else {
        ServerPasswordField(
            state = form.password,
            label = stringResource(R.string.storage_edit_server_password),
            errors = errors,
            key = KEY_PASSWORD,
            isEnabled = isEnabled,
            isVisible = form.isPasswordVisible,
        )
    }
}

// Закрытый ключ — несколько строк моноширинным, справа значок: прочитать из файла. Под полем — что вставить; пока файл
// читается — «Читаем ключ из файла…»
@Composable
private fun PrivateKeyField(
    state: TextFieldState,
    errors: ServerFormErrors,
    isEnabled: Boolean,
    isReading: Boolean,
    onOpenFile: () -> Unit,
) {
    ClearErrorOnEdit(state, errors, KEY_PRIVATE_KEY)
    val errorRes = errors[KEY_PRIVATE_KEY]
    MftlrsTextField(
        state = state,
        modifier = Modifier
            .padding(horizontal = MFTLRS_SIDE_PADDING)
            .focusRequester(errors.focusRequester(KEY_PRIVATE_KEY)),
        label = stringResource(R.string.storage_edit_sftp_server_private_key),
        supportingText = when {
            isReading -> stringResource(R.string.storage_edit_sftp_server_private_key_reading)
            errorRes != null -> stringResource(errorRes)
            else -> stringResource(R.string.storage_edit_sftp_server_private_key_hint)
        },
        isError = errorRes != null && !isReading,
        isEnabled = isEnabled,
        trailingIcon = {
            MftlrsIconButton(
                onClick = onOpenFile,
                label = stringResource(R.string.storage_edit_sftp_server_private_key_open_file),
                enabled = isEnabled,
            ) {
                Icon(
                    painter = painterResource(R.drawable.file_icon_white_24dp),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        keyboardType = KeyboardType.Ascii,
        autoCorrectEnabled = false,
        minLines = PRIVATE_KEY_MIN_LINES,
        maxLines = PRIVATE_KEY_MAX_LINES,
        isMonospace = true,
    )
}

// Добавление по ключу: ошибка адреса и ошибка соединения
@PreviewLightDark
@Composable
private fun SftpServerPageAddPreview() {
    ServerFormPreview(title = stringResource(R.string.storage_edit_sftp_server_title_add)) { errors ->
        SftpServerFields(
            form = SftpServerForm(
                name = rememberTextFieldState("nas local"),
                host = rememberTextFieldState("nas local"),
                port = rememberTextFieldState("22"),
                path = rememberTextFieldState("/"),
                username = rememberTextFieldState("user"),
                isPublicKey = remember { mutableStateOf(true) },
                password = rememberTextFieldState(),
                privateKey = rememberTextFieldState("-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA"),
                privateKeyPassword = rememberTextFieldState(),
                isPasswordVisible = remember { mutableStateOf(false) },
            ),
            errors = errors,
            isAdding = true,
            isEnabled = true,
            isPrivateKeyReading = false,
            onOpenPrivateKeyFile = {},
        )
    }
}
