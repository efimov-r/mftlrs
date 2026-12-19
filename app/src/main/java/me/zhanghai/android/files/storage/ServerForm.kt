/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsErrorText
import me.zhanghai.android.files.ui.compose.MftlrsPasswordField
import me.zhanghai.android.files.ui.compose.MftlrsSegmentedRow
import me.zhanghai.android.files.ui.compose.MftlrsButtonWork
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.compose.rememberMftlrsButtonWork
import me.zhanghai.android.files.ui.compose.rememberMftlrsHeld
import me.zhanghai.android.files.ui.compose.rememberMftlrsLastNonNull
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.takeIfNotEmpty
import me.zhanghai.android.files.util.valueCompat
import java.net.URI

// Общее у форм серверов (FtpServerPage, SftpServerPage, SmbServerPage, WebDavServerPage): раскладка, соединение,
// поля с пояснениями, ошибки полей, имя по умолчанию, порт по протоколу, адрес, вставленный целиком

internal const val KEY_HOST = "host"
internal const val KEY_PORT = "port"
internal const val KEY_PATH = "path"
internal const val KEY_USERNAME = "username"
internal const val KEY_PASSWORD = "password"
internal const val KEY_NAME = "name"

private val FIELD_GAP = 8.dp
private val FIELDS_TOP_PADDING = 8.dp // подпись поля — на рамке, над ним
private val SHEET_BOTTOM_PADDING = 16.dp
private val PORT_FIELD_WIDTH = 112.dp
private val SEGMENTS_LABEL_GAP = 4.dp
private const val PASTE_MIN_LENGTH = 2 // столько символов разом — вставка, а не набор

// Сервер формы правки; его удалили (в другом окне) — страница уходит сама, пока уходит — с ним, каким он был (null —
// только если его не было с самого начала)
@Composable
internal inline fun <reified T : Storage> MftlrsPageScope.observeServer(storageId: Long): T? {
    val storages by Settings.STORAGES.observeAsState(Settings.STORAGES.valueCompat)
    val server = storages.find { it.id == storageId } as? T
    if (server == null) LaunchedEffect(Unit) { back() }
    return rememberMftlrsLastNonNull(server)
}

// Форма сервера целиком: поля, ошибка соединения и кнопки. Главная кнопка проверяет соединение и сохраняет —
// «Соединиться и добавить» или «Сохранить» (владелец, 2026-12-06: проверка и в правке; ServerConnectionViewModel —
// новое соединение, пока идёт — поля неактивны, «Отменить» её бросает), вторая сохраняет без проверки — «Добавить без
// проверки» или «Сохранить без проверки». После — backPast(AddStoragePage) или back(); onSaved — своё (форма по ссылке
// открывает сервер): сервер и имя файла, если путь вёл на файл (проверка сохранила его папку). build — сервер из полей
// или null (ошибки — в переданную карту)
@Composable
internal fun MftlrsPageScope.ServerFormContent(
    isAdding: Boolean,
    errors: ServerFormErrors,
    build: (MutableMap<String, Int>) -> Storage?,
    onSaved: ((server: Storage, fileName: String?) -> Unit)? = null,
    fields: @Composable ColumnScope.() -> Unit,
) {
    val connection = viewModel { ServerConnectionViewModel() }
    val connectionState by connection.state.collectAsState()
    val currentOnSaved by rememberUpdatedState(
        onSaved ?: { _, _ -> if (isAdding) backPast(AddStoragePage) else back() }
    )

    // Правка сервера, которого уже нет (удалили в другом окне, форма уходит) — не добавлять его снова
    val canSave = { server: Storage -> isAdding || Settings.STORAGES.valueCompat.any { it.id == server.id } }

    // Сохранён после проверки — кнопка работает, пока форма уходит: иначе на кадры ухода вернулся бы прежний вид
    var isSaved by remember { mutableStateOf(false) }
    LaunchedEffect(connectionState.connected) {
        val connected = connectionState.connected ?: return@LaunchedEffect
        if (!canSave(connected.server)) return@LaunchedEffect
        Storages.addOrReplace(connected.server)
        connection.consumeConnected()
        isSaved = true
        currentOnSaved(connected.server, connected.fileName)
    }

    val buildServer = {
        val newErrors = mutableMapOf<String, Int>()
        val built = build(newErrors)
        errors.show(newErrors)
        connection.clearError()
        built
    }
    val onSave = {
        buildServer()?.takeIf(canSave)?.let {
            Storages.addOrReplace(it)
            currentOnSaved(it, null)
        }
        Unit
    }
    // Кнопка с крутилкой (владелец, 2026-12-19, MftlrsButtonWork): с нажатия главная плавно сменяет текст крутилкой,
    // вторая — перетекает в «Отменить», поля бледнеют и не принимают касаний — медленно в начале, быстрый отказ почти не
    // виден. Пока ждём, прежняя ошибка остаётся — новая сменит её разом
    val isConnecting = connectionState.isConnecting
    val work = rememberMftlrsButtonWork(isConnecting || isSaved)
    val connectionError = rememberMftlrsHeld(connectionState.error, work)
    val onConnect = { buildServer()?.let { connection.connect(it) } }
    val connectText = stringResource(if (isAdding) R.string.storage_edit_server_connect_and_add else R.string.save)
    val trustText = stringResource(R.string.storage_ftps_certificate_trust)
    val saveUncheckedText =
        stringResource(if (isAdding) R.string.storage_edit_server_add else R.string.storage_edit_server_save_unchecked)
    val cancelText = stringResource(R.string.storage_edit_server_cancel)
    // Сертификат FTPS не подтверждён — главная кнопка доверяет ему и соединяется снова (вариант «А»)
    val certificateRejected = connectionError?.certificateRejected
    val primary = if (certificateRejected != null) {
        MftlrsChoiceButton(
            trustText, MftlrsChoiceRole.PRIMARY,
            {
                FtpsCertificates.accept(certificateRejected.host, certificateRejected.port)
                onConnect()
            },
            otherTexts = listOf(connectText),
        )
    } else {
        MftlrsChoiceButton(connectText, MftlrsChoiceRole.PRIMARY, { onConnect() }, otherTexts = listOf(trustText))
    }
    val secondary = MftlrsChoiceButton(
        saveUncheckedText, MftlrsChoiceRole.SECONDARY, onSave,
        // Крутилка держится и после ответа — отменять тогда нечего
        whileWorking = MftlrsChoiceButton(
            cancelText, MftlrsChoiceRole.CANCEL, { if (isConnecting) connection.cancel() },
        ),
    )
    ServerForm(connectionError = connectionError, buttons = listOf(primary, secondary), work = work, fields = fields)
}

// Поля прокручиваются, ошибка соединения — в конце полей (длинная: пояснения и ответ системы), при появлении форма
// прокручивается к ней; под полями — кнопки: видны всегда, и над клавиатурой. В узком окне страница на всю высоту
// (FULL), в широком — диалог по содержимому, не выше места (BOUNDED). Пока окно ждёт (work), поля бледнеют вместе с
// крутилкой и касаний не принимают
@Composable
private fun MftlrsPageScope.ServerForm(
    connectionError: ServerConnectionError?,
    buttons: List<MftlrsChoiceButton>,
    work: MftlrsButtonWork = MftlrsButtonWork.IDLE,
    fields: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberMftlrsPageObject("scroll") { ScrollState(0) } // переживает переезд панель ↔ диалог
    LaunchedEffect(connectionError) {
        if (connectionError == null) return@LaunchedEffect
        withFrameNanos {} // разметка с ошибкой
        scrollState.animateScrollTo(scrollState.maxValue)
    }
    Column(
        modifier = if (isWide) {
            Modifier
        } else {
            Modifier
                .fillMaxSize()
                .padding(bottom = contentPadding.calculateBottomPadding() + SHEET_BOTTOM_PADDING)
        },
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(scrollState)
                .padding(top = FIELDS_TOP_PADDING, bottom = FIELD_GAP),
            verticalArrangement = Arrangement.spacedBy(FIELD_GAP),
        ) {
            Column(
                modifier = Modifier
                    .graphicsLayer { alpha = lerp(1f, MFTLRS_DISABLED_ALPHA, work.progress) }
                    .then(if (work.isBusy) Modifier.consumeTouches() else Modifier),
                verticalArrangement = Arrangement.spacedBy(FIELD_GAP),
                content = fields,
            )
            connectionError?.let { ServerConnectionErrorText(it) }
        }
        MftlrsChoice(buttons = buttons, buttonsInRow = isWide, work = work)
    }
}

// Касания не доходят до вложенного. Свой ключ: сменив на том же месте другой pointerInput (тап по странице хранилища),
// обработчик перезапустится, а не останется прежним
internal fun Modifier.consumeTouches(): Modifier =
    pointerInput(ConsumeTouchesKey) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

private object ConsumeTouchesKey

// «Не удалось соединиться», пояснение по причине, подсказки о сети, ответ системы — в форме и на странице сервера.
// hasMessage = false — без заголовка: на странице хранилища «Не удалось соединиться …» — в строке с ↻
@Composable
internal fun ServerConnectionErrorText(error: ServerConnectionError, hasMessage: Boolean = true) {
    val details = buildList {
        when (error.problem) {
            ServerConnectionProblem.NOT_FOUND ->
                add(stringResource(R.string.storage_edit_server_error_not_found, error.host))
            ServerConnectionProblem.REFUSED ->
                add(stringResource(R.string.storage_edit_server_error_refused, error.host, error.port, error.service))
            ServerConnectionProblem.NO_RESPONSE -> {
                add(stringResource(R.string.storage_edit_server_error_no_response, error.host))
                if (error.service == SMB_SERVICE) {
                    add(stringResource(R.string.storage_edit_smb_server_error_windows_public))
                }
            }
            ServerConnectionProblem.AUTHENTICATION ->
                add(stringResource(R.string.storage_edit_server_error_authentication))
            ServerConnectionProblem.NO_FOLDER ->
                add(stringResource(R.string.storage_edit_server_error_no_folder, error.path))
            ServerConnectionProblem.CERTIFICATE -> add(stringResource(R.string.storage_edit_server_error_certificate))
            ServerConnectionProblem.HOST_KEY_CHANGED -> error.hostKeyChangedMessage?.let { add(it) }
            ServerConnectionProblem.OLD_SSH_ALGORITHMS ->
                add(stringResource(R.string.storage_edit_server_error_old_ssh_algorithms))
            ServerConnectionProblem.CERTIFICATE_REJECTED -> error.certificateRejected?.let { add(it.message) }
            ServerConnectionProblem.OTHER -> {}
        }
        for (hint in error.networkHints) {
            add(
                when (hint) {
                    is ServerNetworkHint.OutsideNetwork ->
                        stringResource(R.string.storage_edit_server_error_outside_network, error.host, hint.subnet)
                    ServerNetworkHint.Vpn -> stringResource(R.string.storage_edit_server_error_vpn)
                    is ServerNetworkHint.PrivateDns ->
                        stringResource(R.string.storage_edit_server_error_private_dns, hint.serverName)
                }
            )
        }
    }
    MftlrsErrorText(
        message = if (hasMessage) stringResource(R.string.storage_edit_server_connect_error) else null,
        reason = error.reason.takeIf { isServerConnectionReasonShown(it, error.host) }
            ?.let { stringResource(R.string.storage_edit_server_error_reason, it) },
        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp),
        details = details,
    )
}

internal const val SMB_SERVICE = "SMB"

// Ошибки полей: ключ поля → строка ошибки. Видны под полем после нажатия кнопки, пропадают при правке поля; первое поле
// с ошибкой получает фокус — форма прокручивается к нему
@Stable
internal class ServerFormErrors(private val state: MutableState<Map<String, Int>>) {
    private val focusRequesters = mutableMapOf<String, FocusRequester>()

    @StringRes
    operator fun get(key: String): Int? = state.value[key]

    fun focusRequester(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    // Ошибки проверки — все сразу; пусто — форма верна
    fun show(errors: Map<String, Int>) {
        state.value = errors
        val first = errors.keys.firstOrNull() ?: return
        runCatching { focusRequesters[first]?.requestFocus() } // поле могли скрыть
    }

    fun put(key: String, @StringRes errorRes: Int) {
        state.value += key to errorRes
    }

    fun clear(key: String) {
        if (key in state.value) state.value -= key
    }
}

@Composable
internal fun rememberServerFormErrors(): ServerFormErrors {
    val state = rememberMftlrsPageState("errors") { emptyMap<String, Int>() }
    return remember(state) { ServerFormErrors(state) }
}

// Поле формы с отступами по бокам. Под полем — ошибка из errors по key (пропадает при правке), иначе пояснение hint.
// Адреса, пути и имена пользователей клавиатура не правит
@Composable
internal fun ServerTextField(
    state: TextFieldState,
    label: String,
    errors: ServerFormErrors,
    key: String,
    isEnabled: Boolean,
    hint: String? = null,
    keyboardType: KeyboardType = KeyboardType.Uri,
    autoCorrectEnabled: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
) {
    ClearErrorOnEdit(state, errors, key)
    val errorRes = errors[key]
    MftlrsTextField(
        state = state,
        modifier = Modifier
            .padding(horizontal = MFTLRS_SIDE_PADDING)
            .focusRequester(errors.focusRequester(key)),
        label = label,
        supportingText = errorRes?.let { stringResource(it) } ?: hint,
        isError = errorRes != null,
        isEnabled = isEnabled,
        keyboardType = keyboardType,
        autoCorrectEnabled = autoCorrectEnabled,
        imeAction = imeAction,
    )
}

// Пароль формы: видимость — одна на страницу (isVisible). Под полем — ошибка или пояснение hint
@Composable
internal fun ServerPasswordField(
    state: TextFieldState,
    label: String,
    errors: ServerFormErrors,
    key: String,
    isEnabled: Boolean,
    isVisible: MutableState<Boolean>,
    hint: String? = null,
) {
    ClearErrorOnEdit(state, errors, key)
    val errorRes = errors[key]
    MftlrsPasswordField(
        state = state,
        label = label,
        isVisible = isVisible.value,
        onVisibleChange = { isVisible.value = it },
        modifier = Modifier
            .padding(horizontal = MFTLRS_SIDE_PADDING)
            .focusRequester(errors.focusRequester(key)),
        supportingText = errorRes?.let { stringResource(it) } ?: hint,
        isError = errorRes != null,
        isEnabled = isEnabled,
        imeAction = ImeAction.Next,
    )
}

// «Имя сервера» — первым полем, только при добавлении: пока его не правили, повторяет имя по умолчанию (defaultName —
// из адреса и пути); стёрли — снова повторяет
@Composable
internal fun ServerNameField(
    state: TextFieldState,
    errors: ServerFormErrors,
    isEnabled: Boolean,
    defaultName: () -> String,
) {
    val currentDefaultName by rememberUpdatedState(defaultName)
    LaunchedEffect(state) {
        var oldDefaultName = currentDefaultName()
        snapshotFlow { currentDefaultName() }.collect { newDefaultName ->
            val name = state.text.toString()
            val newName = followServerName(name, oldDefaultName, newDefaultName)
            if (newName != name) state.setTextAndPlaceCursorAtEnd(newName)
            oldDefaultName = newDefaultName
        }
    }
    ServerTextField(
        state = state,
        label = stringResource(R.string.storage_edit_server_name),
        errors = errors,
        key = KEY_NAME,
        isEnabled = isEnabled,
        keyboardType = KeyboardType.Text,
        autoCorrectEnabled = true,
    )
}

// Адрес и порт в одну строку: порт узкий, в пустом — порт протокола по умолчанию. Пояснений нет (владелец: что такое
// адрес и порт, объяснять не нужно)
@Composable
internal fun ServerHostPortRow(
    hostField: TextFieldState,
    portField: TextFieldState,
    defaultPort: Int,
    errors: ServerFormErrors,
    isEnabled: Boolean,
) {
    ClearErrorOnEdit(hostField, errors, KEY_HOST)
    ClearErrorOnEdit(portField, errors, KEY_PORT)
    val hostErrorRes = errors[KEY_HOST]
    val portErrorRes = errors[KEY_PORT]
    Row(
        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING),
        horizontalArrangement = Arrangement.spacedBy(FIELD_GAP),
        verticalAlignment = Alignment.Top,
    ) {
        MftlrsTextField(
            state = hostField,
            modifier = Modifier
                .weight(1f)
                .focusRequester(errors.focusRequester(KEY_HOST)),
            label = stringResource(R.string.storage_edit_server_host),
            supportingText = hostErrorRes?.let { stringResource(it) },
            isError = hostErrorRes != null,
            isEnabled = isEnabled,
            keyboardType = KeyboardType.Uri,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        )
        MftlrsTextField(
            state = portField,
            modifier = Modifier
                .width(PORT_FIELD_WIDTH)
                .focusRequester(errors.focusRequester(KEY_PORT)),
            label = stringResource(R.string.storage_edit_server_port),
            placeholder = defaultPort.toString(),
            supportingText = portErrorRes?.let { stringResource(it) },
            isError = portErrorRes != null,
            isEnabled = isEnabled,
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Next,
        )
    }
}

// «Путь на сервере»: «/» в начале; пояснение — только у WebDAV (путь Nextcloud не угадать)
@Composable
internal fun ServerPathField(
    state: TextFieldState,
    errors: ServerFormErrors,
    isEnabled: Boolean,
    hint: String? = null,
) {
    ServerTextField(
        state = state,
        label = stringResource(R.string.storage_edit_server_path),
        errors = errors,
        key = KEY_PATH,
        isEnabled = isEnabled,
        hint = hint,
    )
}

// Выбор из 2–3 (протокол, вход, режим FTP) — сегменты с подписью сверху (своей у них нет) и пояснением к выбранному
// снизу; isWarning — пояснение-предупреждение цветом ошибки (протокол без шифрования)
@Composable
internal fun <T> ServerFormSegments(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    isEnabled: Boolean,
    hint: String? = null,
    isWarning: Boolean = false,
) {
    Column(
        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING),
        verticalArrangement = Arrangement.spacedBy(SEGMENTS_LABEL_GAP),
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        MftlrsSegmentedRow(
            options = options,
            selected = selected,
            label = optionLabel,
            onSelect = onSelect,
            isEnabled = isEnabled,
        )
        hint?.let { ServerHint(it, isWarning = isWarning) }
    }
}

// Пояснение мелким серым: под сегментами, под строками «Дополнительно» у FTP; предупреждение — цветом ошибки
@Composable
internal fun ServerHint(text: String, modifier: Modifier = Modifier, isWarning: Boolean = false) {
    Text(
        text = text,
        modifier = modifier,
        color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

// Ошибка поля пропадает при его правке
@Composable
internal fun ClearErrorOnEdit(state: TextFieldState, errors: ServerFormErrors, key: String) {
    LaunchedEffect(state, errors, key) {
        snapshotFlow { state.text.toString() }
            .drop(1)
            .collect { errors.clear(key) }
    }
}

// Вставили в поле адреса ссылку (вставленный кусок сам с «://» или «\\») — сразу разложить по полям (onAddress).
// Набор не трогаем, даже если клавиатура присылает его кусками: «ftp://a» на полуслове ушло бы в другие поля, а
// дальше набиралось бы в адрес. Набранное целиком и «user@host:port» раскладывает build формы при нажатии кнопки
@Composable
internal fun ServerAddressPasteEffect(host: TextFieldState, onAddress: (ServerAddress) -> Unit) {
    val currentOnAddress by rememberUpdatedState(onAddress)
    LaunchedEffect(host) {
        var oldText = host.text.toString()
        snapshotFlow { host.text.toString() }.collect { text ->
            val inserted = insertedText(oldText, text)
            oldText = text
            if (inserted.length < PASTE_MIN_LENGTH || ("://" !in inserted && !inserted.startsWith("\\\\"))) {
                return@collect
            }
            parseServerAddress(text)?.let { currentOnAddress(it) }
        }
    }
}

// Форма открыта по ссылке из другого приложения (ServerLinks) — разложить её по полям один раз: после поворота и
// возврата со страницы кодировки поля уже могли поправить
@Composable
internal fun ServerLinkEffect(link: String?, onAddress: (ServerAddress) -> Unit) {
    if (link == null) return
    val isApplied = rememberMftlrsPageState("linkApplied") { false }
    val currentOnAddress by rememberUpdatedState(onAddress)
    LaunchedEffect(link) {
        if (isApplied.value) return@LaunchedEffect
        isApplied.value = true
        parseServerAddress(link)?.let { currentOnAddress(it) }
    }
}

// Что вставили: новый текст без общего начала и конца со старым
private fun insertedText(oldText: String, newText: String): String {
    val prefixLength = oldText.commonPrefixWith(newText).length
    val suffixLength = oldText.substring(prefixLength).commonSuffixWith(newText.substring(prefixLength)).length
    return newText.substring(prefixLength, newText.length - suffixLength)
}

// Порт следует за протоколом, пока его не правили: в поле — порт прежнего протокола по умолчанию или пусто
internal fun followServerPort(port: TextFieldState, oldDefaultPort: Int, newDefaultPort: Int) {
    val text = port.text.toString().trim()
    if (text.isEmpty() || text == oldDefaultPort.toString()) port.setTextAndPlaceCursorAtEnd(newDefaultPort.toString())
}

// Части адреса из ссылки — в общие поля: адрес, порт, путь (с «/» в начале), пароль. Протокол, имя пользователя и
// способ входа раскладывает форма
internal fun applyServerAddress(
    address: ServerAddress,
    host: TextFieldState,
    port: TextFieldState,
    path: TextFieldState,
    password: TextFieldState?,
) {
    host.setTextAndPlaceCursorAtEnd(address.host)
    address.port?.let { port.setTextAndPlaceCursorAtEnd(it.toString()) }
    address.path?.let { path.setTextAndPlaceCursorAtEnd(serverPathFieldText(normalizeServerPath(it))) }
    address.password?.let { password?.setTextAndPlaceCursorAtEnd(it) }
}

// Своё имя при добавлении: пустое или как по умолчанию — своего нет, подпись следует за адресом
internal fun serverCustomName(nameText: String, defaultName: String): String? =
    nameText.trim().takeIf { it.isNotEmpty() && it != defaultName }

// Хост для Authority: в квадратных скобках, если IPv6; пустой или неверный — ошибка в errors
internal fun parseServerHost(text: String, errors: MutableMap<String, Int>): String? {
    val host = text.trim().takeIfNotEmpty()?.let { URI::class.canonicalizeHost(it) }
    when {
        host == null -> errors[KEY_HOST] = R.string.storage_edit_server_host_error_empty
        !URI::class.isValidHost(host) -> errors[KEY_HOST] = R.string.storage_edit_server_host_error_invalid
        else -> return host
    }
    return null
}

// Порт: пустой — по умолчанию; не число от 1 до 65535 — ошибка в errors
internal fun parseServerPort(text: String, defaultPort: Int, errors: MutableMap<String, Int>): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return defaultPort
    val port = trimmed.toIntOrNull()?.takeIf { it in 1..65535 }
    if (port == null) errors[KEY_PORT] = R.string.storage_edit_server_port_error_invalid
    return port
}

// Поле пустое — ошибка в errors
internal fun requireServerField(
    text: String,
    key: String,
    errors: MutableMap<String, Int>,
    @StringRes emptyErrorRes: Int,
): String? {
    val value = text.takeIfNotEmpty()
    if (value == null) errors[key] = emptyErrorRes
    return value
}

// Имя пользователя для примера пути в пояснении (/home/…): не ввели — «user»
internal fun serverHintUsername(username: TextFieldState): String =
    username.text.toString().trim().takeIfNotEmpty() ?: "user"

// Превью формы добавления в панели снизу: поля, ошибка соединения и кнопки. Поля — без хранилища записи
@Composable
internal fun ServerFormPreview(title: String, fields: @Composable (ServerFormErrors) -> Unit) {
    PagePreview(title = title, isDialog = false, hasBack = true) {
        Column(
            modifier = Modifier.padding(top = FIELDS_TOP_PADDING),
            verticalArrangement = Arrangement.spacedBy(FIELD_GAP),
        ) {
            val errors = remember {
                ServerFormErrors(mutableStateOf(mapOf(KEY_HOST to R.string.storage_edit_server_host_error_invalid)))
            }
            fields(errors)
            ServerConnectionErrorText(
                ServerConnectionError(
                    problem = ServerConnectionProblem.NO_RESPONSE,
                    reason = "failed to connect to /192.168.1.2 (port 21) after 10000ms",
                    host = "192.168.1.2",
                    port = 21,
                    path = "/",
                    service = "FTP",
                    networkHints = listOf(ServerNetworkHint.OutsideNetwork("192.168.0.0/24")),
                )
            )
            MftlrsChoice(
                buttons = listOf(
                    MftlrsChoiceButton(
                        stringResource(R.string.storage_edit_server_connect_and_add), MftlrsChoiceRole.PRIMARY, {},
                    ),
                    MftlrsChoiceButton(
                        stringResource(R.string.storage_edit_server_add), MftlrsChoiceRole.SECONDARY, {},
                    ),
                ),
            )
        }
    }
}
