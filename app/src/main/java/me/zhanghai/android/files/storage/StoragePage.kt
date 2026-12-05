/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import android.os.storage.StorageVolume
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.provider.ftp.client.CertificateRejection
import me.zhanghai.android.files.provider.ftp.client.Protocol
import me.zhanghai.android.files.provider.ftp.client.ServerCertificate
import me.zhanghai.android.files.provider.sftp.client.HostKey
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.MftlrsCard
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsNavigationRow
import me.zhanghai.android.files.ui.compose.MftlrsSwitchRow
import me.zhanghai.android.files.ui.compose.MftlrsTextField
import me.zhanghai.android.files.ui.compose.MftlrsTextRow
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.isMounted
import me.zhanghai.android.files.util.valueCompat
import java.util.Locale

// Поле «Имя»: сверху и снизу поровну — под рамкой до текста следующей строки 16 dp, как над ней (владелец, 2026-12-06)
private val FIELD_VERTICAL_PADDING = 8.dp
// Подтверждение удаления в узком окне: карточка под строкой «Удалить»
private val CONFIRM_TOP_PADDING = 8.dp
private val CONFIRM_BOTTOM_PADDING = 16.dp
private val CONFIRM_CARD_PADDING = 16.dp
private val CONFIRM_TEXT_BOTTOM_PADDING = 8.dp // с отступом MftlrsChoice до кнопок — 16 dp
// Проверка соединения: крутилка на месте значка строки
private val PROGRESS_SIZE = 24.dp
private val PROGRESS_STROKE_WIDTH = 2.dp
private const val MILLIS_PER_SECOND = 1000L

// Хранилище — страница поверх списка «Хранилища» или панели мест (карандаш): имя, путь (у серверов вместо адреса —
// «Параметры подключения» с адресом под ним, тап — страница формы, и «Проверить соединение»), «Показывать в панели
// мест», у добавленных — «Удалить» с подтверждением на месте. Всё применяется сразу, как в остальных настройках.
// Хранилища нет (удалено) — страница уходит сама
@Parcelize
internal data class StoragePage(private val storageId: Long) : MftlrsPage {
    @Composable
    override fun title(): String? {
        val context = LocalContext.current
        // Имя при открытии: заголовок не меняется на каждую букву в поле. Ключ — хранилище: заголовок у контейнера
        // считается в одном месте композиции, и без ключа страница хранилища поверх другой взяла бы его имя
        return remember(storageId) { Settings.STORAGES.valueCompat.find { it.id == storageId }?.getName(context) }
    }

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val storages by Settings.STORAGES.observeAsState(Settings.STORAGES.valueCompat)
        val storage = storages.find { it.id == storageId }
        if (storage == null) {
            LaunchedEffect(Unit) { back() }
            return
        }
        val nameField = rememberMftlrsPageTextFieldState("name", storage.getName(context))
        var isRemoveConfirming by rememberMftlrsPageState("removeConfirming") { false } // переживает смену ширины
        val volumes by StorageVolumeListLiveData.observeAsState(StorageVolumeListLiveData.valueCompat)
        val access = produceState<AndroidAppDirectoryAccess?>(null, storage) {
            if (storage is AndroidAppDirectory) value = withContext(Dispatchers.IO) { storage.getAccess() }
        }.value
        val knownHosts by SftpKnownHosts.state.collectAsState()
        val hostKeys = (storage as? SftpServer)?.let {
            val id = SftpKnownHosts.id(it.authority.host, it.authority.port)
            StorageHostKeys(knownHosts.knownKeys[id], knownHosts.newKeys[id])
        }
        val ftpsCertificates by FtpsCertificates.state.collectAsState()
        val certificates = (storage as? FtpServer)?.takeIf { it.authority.protocol != Protocol.FTP }?.let {
            val id = FtpsCertificates.id(it.authority.host, it.authority.port)
            StorageCertificates(ftpsCertificates.accepted[id], ftpsCertificates.rejected[id])
        }
        val connection = viewModel { ServerConnectionViewModel() }
        val connectionState by connection.state.collectAsState()

        // Имя сохраняется по мере ввода: пустое или как у системы — системное
        LaunchedEffect(nameField) {
            snapshotFlow { nameField.text.toString() }.drop(1).collect { text ->
                val current = Settings.STORAGES.valueCompat.find { it.id == storageId } ?: return@collect
                val customName = text.takeIf { it.isNotEmpty() && it != current.getDefaultName(context) }
                if (customName != current.customName) Storages.replace(current.withSettings(customName, current.isVisible))
            }
        }

        // Подтверждение на месте (узкое окно): тап по пустому месту страницы и «Назад» сворачивают его, а не уходят со
        // страницы. Свой BackHandler — исключение из правила «Назад» только у контейнера: включается лишь на это время
        val isInlineConfirming = isRemoveConfirming && !isWide
        BackHandler(enabled = isInlineConfirming) { isRemoveConfirming = false }

        MftlrsChildPageContent(
            modifier = if (isInlineConfirming) {
                Modifier.pointerInput(Unit) { detectTapGestures { isRemoveConfirming = false } }
            } else {
                Modifier
            },
        ) {
            StoragePageContent(
                state = storagePageState(
                    storage, volumes.filter { !it.isPrimary && it.isMounted }, access, hostKeys, certificates, context,
                ),
                nameField = nameField,
                isRemoveConfirming = isInlineConfirming,
                onVisibleChange = { Storages.replace(storage.withSettings(storage.customName, it)) },
                // Итог проверки — о прежних параметрах: уходя их править, сбросить
                onConnectionSettings = {
                    connection.cancel()
                    connectionSettingsPage(storage)?.let { open(it) }
                },
                // Подтверждение на месте — только в узком окне; в широком — страница-вопрос в том же диалоге
                onRemoveClick = {
                    if (isWide) open(RemoveStoragePage(storageId)) else isRemoveConfirming = !isRemoveConfirming
                },
                onRemoveCancel = { isRemoveConfirming = false },
                onRemove = { Storages.remove(storage) }, // страница уйдёт сама: хранилища больше нет
                // Доверились — сразу проверить снова (владелец, 2026-12-06)
                onTrustNewHostKey = {
                    (storage as? SftpServer)?.let { SftpKnownHosts.acceptNewHostKey(it.authority.host, it.authority.port) }
                    connection.connect(storage)
                },
                onTrustCertificate = {
                    (storage as? FtpServer)?.let { FtpsCertificates.accept(it.authority.host, it.authority.port) }
                    connection.connect(storage)
                },
                connectionCheck = connectionState,
                onCheckConnection = { connection.connect(storage) },
                onCancelConnectionCheck = connection::cancel,
            )
        }
    }
}

// Что показывает страница — готовыми строками
private class StoragePageState(
    val name: String,
    val defaultName: String?, // null — имени нет («Внешнее хранилище»)
    val pathLabel: String,
    val path: String, // путь, адрес или подключённые тома
    val accessText: String?, // Android/data и obb: каким путём откроется
    val isVisible: Boolean,
    val isVisibleWhenConnected: Boolean, // «Внешнее хранилище»: показывать — когда подключено
    val hasConnectionSettings: Boolean, // сервер: параметры подключения и проверка соединения
    val isRemovable: Boolean,
    val hostKeys: StorageHostKeys? = null, // ключ сервера SFTP; не SFTP — null
    val certificates: StorageCertificates? = null, // сертификат сервера FTPS; не FTPS — null
)

// Ключ сервера SFTP: известный (null — ещё нет) и присланный вместо него (ждёт «Доверять новому ключу»)
private class StorageHostKeys(val known: HostKey?, val newKey: HostKey?)

// Сертификат сервера FTPS: принятый человеком (null — проверяет система) и неподтверждённый (ждёт «Доверять»)
private class StorageCertificates(val accepted: ServerCertificate?, val rejected: CertificateRejection?)

@Composable
private fun storagePageState(
    storage: Storage,
    volumes: List<StorageVolume>,
    access: AndroidAppDirectoryAccess?,
    hostKeys: StorageHostKeys?,
    certificates: StorageCertificates?,
    context: Context,
): StoragePageState {
    val pathLabel = stringResource(
        when {
            storage is ExternalStorageVolumes -> R.string.storage_connected
            storage.linuxPath != null -> R.string.storage_path
            else -> R.string.storage_address
        },
    )
    val path = when (storage) {
        is ExternalStorageVolumes -> if (volumes.isEmpty()) {
            stringResource(R.string.storage_not_connected)
        } else {
            volumes.joinToString("\n") { "${it.getDescription(context)} — ${it.pathCompat}" }
        }
        else -> storageAddress(storage)
    }
    return StoragePageState(
        name = storage.getName(context),
        defaultName = if (storage is ExternalStorageVolumes) null else storage.getDefaultName(context),
        pathLabel = pathLabel,
        path = path,
        accessText = access?.let { androidAppDirectoryAccessText(it) },
        isVisible = storage.isVisible,
        isVisibleWhenConnected = storage is ExternalStorageVolumes,
        hasConnectionSettings = connectionSettingsPage(storage) != null,
        isRemovable = storage.isRemovable,
        hostKeys = hostKeys,
        certificates = certificates,
    )
}

// Форма параметров подключения сервера; не сервер — null
private fun connectionSettingsPage(storage: Storage): MftlrsPage? =
    when (storage) {
        is FtpServer -> FtpServerPage(storage.id)
        is SftpServer -> SftpServerPage(storage.id)
        is SmbServer -> SmbServerPage(storage.id)
        is WebDavServer -> WebDavServerPage(storage.id)
        else -> null
    }

// Путь или адрес хранилища: у серверов — с протоколом, пользователем, портом и папкой («SFTP · user@host:2222/Photos»;
// имя по умолчанию — короче, без пользователя и порта), у папки через системный выбор — путь тома или адрес провайдера
internal fun storageAddress(storage: Storage): String {
    val (protocol, relativePath) = when (storage) {
        is FtpServer -> storage.authority.protocol.name to storage.relativePath
        is SftpServer -> "SFTP" to storage.relativePath
        is SmbServer -> "SMB" to storage.relativePath
        is WebDavServer -> "WebDAV" to storage.relativePath
        else -> return storage.linuxPath ?: storage.description
    }
    return "$protocol · ${serverDefaultName(storage.description, relativePath)}"
}

// Вторая строка в списке: как storageAddress, но у папки через системный выбор вместо адреса провайдера
// (content://…) — что это за хранилище; адрес — на его странице
internal fun storageListDetail(storage: Storage, context: Context): String =
    if (storage is DocumentTree && storage.linuxPath == null) {
        context.getString(R.string.storage_add_storage_document_tree)
    } else {
        storageAddress(storage)
    }

@Composable
internal fun androidAppDirectoryAccessText(access: AndroidAppDirectoryAccess): String? =
    when (access) {
        AndroidAppDirectoryAccess.DIRECT -> null
        AndroidAppDirectoryAccess.SHIZUKU -> stringResource(R.string.storage_access_shizuku)
        AndroidAppDirectoryAccess.ROOT -> stringResource(R.string.storage_access_root)
        AndroidAppDirectoryAccess.DOCUMENTS_UI -> stringResource(R.string.storage_access_documents_ui)
        AndroidAppDirectoryAccess.NONE -> stringResource(R.string.storage_access_none)
    }

@Composable
private fun StoragePageContent(
    state: StoragePageState,
    nameField: TextFieldState,
    isRemoveConfirming: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    onConnectionSettings: () -> Unit,
    onRemoveClick: () -> Unit,
    onRemoveCancel: () -> Unit,
    onRemove: () -> Unit,
    onTrustNewHostKey: () -> Unit = {},
    onTrustCertificate: () -> Unit = {},
    connectionCheck: ServerConnectionState = ServerConnectionState(),
    onCheckConnection: () -> Unit = {},
    onCancelConnectionCheck: () -> Unit = {},
) {
    if (state.defaultName != null) {
        MftlrsTextField(
            state = nameField,
            modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = FIELD_VERTICAL_PADDING),
            label = stringResource(R.string.storage_name),
            placeholder = state.defaultName,
        )
    }
    if (state.hasConnectionSettings) {
        // Сервер: адрес и вход в его параметры — одна строка сразу под именем (владелец, 2026-12-05, вариант «Б»)
        MftlrsNavigationRow(stringResource(R.string.storage_connection_settings), state.path, onConnectionSettings)
    } else {
        FilePropertyItem(label = state.pathLabel, text = state.path)
    }
    state.hostKeys?.let { HostKeyItems(it, onTrustNewHostKey) }
    state.certificates?.let { CertificateItems(it, onTrustCertificate) }
    if (state.hasConnectionSettings) {
        ConnectionCheckItems(connectionCheck, onCheckConnection, onCancelConnectionCheck)
    }
    if (state.accessText != null) {
        FilePropertyItem(label = stringResource(R.string.storage_opens), text = state.accessText)
    }
    MftlrsSwitchRow(
        text = stringResource(R.string.storage_show_in_places),
        isChecked = state.isVisible,
        supportingText = if (state.isVisibleWhenConnected) stringResource(R.string.storage_show_in_places_when_connected) else null,
        onCheckedChange = onVisibleChange,
    )
    if (state.isRemovable) {
        // Подтверждение в узком окне — здесь же, под строкой: панель не сжимается, как с отдельной страницей-вопросом.
        // Кнопки — ниже текста, не под пальцем; пока подтверждение открыто, строка серая, повторный тап сворачивает
        val colorScheme = MaterialTheme.colorScheme
        val removeColor by animateColorAsState(
            targetValue = if (isRemoveConfirming) {
                colorScheme.onSurface.copy(alpha = MFTLRS_DISABLED_ALPHA)
            } else {
                colorScheme.error
            },
            label = "removeColor",
        )
        CompositionLocalProvider(LocalContentColor provides removeColor) {
            MftlrsTextRow(
                text = stringResource(R.string.remove),
                onClick = onRemoveClick,
                leading = {
                    Icon(
                        painter = painterResource(R.drawable.delete_icon_control_normal_24dp),
                        contentDescription = null,
                        tint = removeColor,
                    )
                },
            )
        }
        // Место растёт плавно, карточка проявляется целиком, а не открывается по кусочку сверху вниз
        AnimatedVisibility(
            visible = isRemoveConfirming,
            enter = expandVertically(clip = false) + fadeIn(),
            exit = shrinkVertically(clip = false) + fadeOut(),
        ) {
            MftlrsCard(
                modifier = Modifier
                    .padding(
                        start = MFTLRS_SIDE_PADDING,
                        top = CONFIRM_TOP_PADDING,
                        end = MFTLRS_SIDE_PADDING,
                        bottom = CONFIRM_BOTTOM_PADDING,
                    )
                    .pointerInput(Unit) { detectTapGestures {} }, // тап по самой карточке подтверждение не сворачивает
            ) {
                MftlrsChoice(
                    buttons = listOf(
                        MftlrsChoiceButton(stringResource(R.string.remove), MftlrsChoiceRole.PRIMARY, onRemove),
                        MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, onRemoveCancel),
                    ),
                    horizontalPadding = CONFIRM_CARD_PADDING,
                ) {
                    Text(
                        text = stringResource(R.string.storage_remove_message_format, state.name),
                        modifier = Modifier.padding(top = CONFIRM_CARD_PADDING, bottom = CONFIRM_TEXT_BOTTOM_PADDING),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Spacer(modifier = Modifier.height(CONFIRM_CARD_PADDING))
            }
        }
    }
}

// Ключ сервера SFTP (владелец, 2026-12-06, вариант «А»): известный — тип и отпечаток с копированием, ещё нет —
// «запомнится при первом подключении»; сменился — присланный ключ, пояснение цветом ошибки и «Доверять новому ключу».
// Ошибка в списке и операциях только объясняет и отсылает сюда
@Composable
private fun HostKeyItems(hostKeys: StorageHostKeys, onTrustNewHostKey: () -> Unit) {
    val known = hostKeys.known
    FilePropertyItem(
        label = stringResource(R.string.storage_sftp_host_key),
        text = known?.displayText ?: stringResource(R.string.storage_sftp_host_key_unknown),
        copyText = known?.fingerprint,
    )
    val newKey = hostKeys.newKey ?: return
    FilePropertyItem(
        label = stringResource(R.string.storage_sftp_host_key_new),
        text = newKey.displayText,
        copyText = newKey.fingerprint,
        errorText = stringResource(R.string.storage_sftp_host_key_new_hint),
    )
    MftlrsTextRow(
        text = stringResource(R.string.storage_sftp_host_key_trust),
        onClick = onTrustNewHostKey,
        leading = {
            Icon(painter = painterResource(R.drawable.check_icon_control_normal_24dp), contentDescription = null)
        },
    )
}

// Сертификат сервера FTPS (владелец, 2026-12-06, вариант «А»): принятый человеком — кому выдан и отпечаток с копированием,
// иначе — «проверяется системой»; не подтверждён — присланный сертификат, причина цветом ошибки и «Доверять этому
// сертификату»
@Composable
private fun CertificateItems(certificates: StorageCertificates, onTrust: () -> Unit) {
    val accepted = certificates.accepted
    FilePropertyItem(
        label = stringResource(R.string.storage_ftps_certificate),
        text = accepted?.displayText ?: stringResource(R.string.storage_ftps_certificate_system),
        copyText = accepted?.fingerprint,
    )
    val rejected = certificates.rejected ?: return
    FilePropertyItem(
        label = stringResource(R.string.storage_ftps_certificate_new),
        text = rejected.certificate.displayText,
        copyText = rejected.certificate.fingerprint,
        errorText = stringResource(R.string.storage_ftps_certificate_new_hint, rejected.reason.text),
    )
    MftlrsTextRow(
        text = stringResource(R.string.storage_ftps_certificate_trust),
        onClick = onTrust,
        leading = {
            Icon(painter = painterResource(R.drawable.check_icon_control_normal_24dp), contentDescription = null)
        },
    )
}

// «Проверить соединение» (владелец, 2026-12-06, вариант «Б»): новое соединение мимо открытых — адрес, вход, ключ SFTP и
// сертификат FTPS проверяются заново. Пока идёт — «Соединение…» с крутилкой и «Отменить» (отдельной кнопкой: двойной тап
// по строке не отменит только что начатую проверку); итог под строкой — «Соединение есть · 120 мс» или та же ошибка, что
// в форме. При открытии страницы сама не проверяет — только по тапу
@Composable
private fun ConnectionCheckItems(check: ServerConnectionState, onCheck: () -> Unit, onCancel: () -> Unit) {
    if (check.isConnecting) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
                .padding(start = MFTLRS_SIDE_PADDING, end = MFTLRS_SIDE_PADDING - 12.dp),
            horizontalArrangement = Arrangement.spacedBy(MFTLRS_ICON_TEXT_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(PROGRESS_SIZE), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(PROGRESS_SIZE - 4.dp), strokeWidth = PROGRESS_STROKE_WIDTH,
                )
            }
            Text(
                text = stringResource(R.string.storage_edit_server_connecting),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
            )
            TextButton(onClick = onCancel) { Text(stringResource(R.string.storage_edit_server_cancel)) }
        }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    MftlrsTextRow(
        text = stringResource(R.string.storage_check_connection),
        onClick = onCheck,
        supportingText = check.connected?.let {
            stringResource(R.string.storage_check_connection_ok, formatConnectionTime(it.elapsedMillis, locale))
        },
        leading = {
            Icon(painter = painterResource(R.drawable.refresh_icon_control_normal_24dp), contentDescription = null)
        },
    )
    check.error?.let { ServerConnectionErrorText(it) }
}

// Время до ответа сервера: «120 мс», «1,4 с» — единицы и запятая по языку (ICU)
private fun formatConnectionTime(millis: Long, locale: Locale): String {
    val uLocale = ULocale.forLocale(locale)
    val measure = if (millis < MILLIS_PER_SECOND) {
        Measure(millis, MeasureUnit.MILLISECOND)
    } else {
        Measure(millis.toDouble() / MILLIS_PER_SECOND, MeasureUnit.SECOND)
    }
    val numberFormat = NumberFormat.getInstance(uLocale).apply { maximumFractionDigits = 1 }
    return MeasureFormat.getInstance(uLocale, MeasureFormat.FormatWidth.SHORT, numberFormat).format(measure)
}

private val PREVIEW_SERVER = StoragePageState(
    name = "NAS",
    defaultName = "nas.local",
    pathLabel = "Адрес",
    path = "SFTP · user@nas.local:2222/Photos",
    accessText = null,
    isVisible = true,
    isVisibleWhenConnected = false,
    hasConnectionSettings = true,
    isRemovable = true,
    hostKeys = StorageHostKeys(
        known = HostKey("ssh-ed25519", "AAAAC3NzaC1lZDI1NTE5AAAAIP9s8pCKTBgWwKq6uRg8nrHTS45jUduLwlaSN+GTY6Z0"),
        newKey = HostKey("ssh-rsa", "AAAAB3NzaC1yc2EAAAADAQABAAAAgQC7"),
    ),
)

private val PREVIEW_ANDROID_DATA = StoragePageState(
    name = "Android/data",
    defaultName = "Android/data",
    pathLabel = "Путь",
    path = "/storage/emulated/0/Android/data",
    accessText = "В системных «Файлах»",
    isVisible = false,
    isVisibleWhenConnected = false,
    hasConnectionSettings = false,
    isRemovable = false,
)

// Панель снизу: сервер — имя, параметры подключения с адресом, переключатель, «Удалить» с раскрытым подтверждением
@PreviewLightDark
@Composable
private fun StoragePageSheetPreview() {
    PagePreview(title = "NAS", isDialog = false, hasBack = true) {
        Column(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            StoragePageContent(PREVIEW_SERVER, rememberTextFieldState("NAS"), true, {}, {}, {}, {}, {})
        }
    }
}

// Диалог: Android/data — без «Удалить», с тем, каким путём откроется
@PreviewLightDark
@Composable
private fun StoragePageDialogPreview() {
    PagePreview(title = "Android/data", isDialog = true, hasBack = true) {
        Column {
            StoragePageContent(PREVIEW_ANDROID_DATA, rememberTextFieldState("Android/data"), false, {}, {}, {}, {}, {})
        }
    }
}
