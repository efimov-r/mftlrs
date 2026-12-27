/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.contentPath
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.supportsThumbnail
import me.zhanghai.android.files.filelist.createShortcutInfo
import me.zhanghai.android.files.filelist.loadShortcutPreviewIcon
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.document.documentId
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.ui.compose.MftlrsCard
import me.zhanghai.android.files.ui.compose.rememberMftlrsButtonWork
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageInputContent
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.ui.theme.MFTLRS_BUTTON_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_DISABLED_ALPHA
import java.io.IOException

private val log = Logger("FileList")

private const val PREVIEW_ICON_TIMEOUT_MILLIS = 15_000L // как у окон, ждущих хранилище
private const val DOCUMENT_ID_TIMEOUT_MILLIS = 15_000L // сверх ожидания иконки: запросы идут одновременно
private val ICON_PREVIEW_SIZE = 56.dp // иконка на рабочем столе
private const val ADAPTIVE_ICON_SCALE = 1.5f // адаптивная иконка 108 dp, лаунчер показывает середину 72 dp
private val OPTION_PADDING = 16.dp
private val OPTION_ICON_TEXT_GAP = 8.dp

// «Создать ярлык» в меню файла: название ярлыка (по умолчанию имя файла) и, если у файла есть превью, выбор иконки —
// из превью или общая. Дальше — системное окно лаунчера «Добавить на главный экран». Иконку из превью окно ждёт само
// (владелец, 2026-12-19): «Создать» работает (MftlrsButtonWork), окно закрывается, когда ярлык отдан лаунчеру; файл на
// сервере — превью читается заново, секунды
@Parcelize
internal data class CreateShortcutPage(val file: FileItem) : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_list_action_create_shortcut)

    @Composable
    override fun MftlrsPageScope.Content() {
        val viewModel = viewModel { ShortcutPinViewModel() }
        val pin by viewModel.pin.collectAsState()
        val work = rememberMftlrsButtonWork(pin != ShortcutPin.IDLE) // отдан лаунчеру — работает, пока окно уходит
        val name = rememberMftlrsPageTextFieldState("name", file.name)
        var withPreview by rememberMftlrsPageState("withPreview") { true }
        var isPreviewFailed by remember { mutableStateOf(false) }
        val thumbnail = remember(file) { if (file.supportsThumbnail) file.contentPath to file.attributes else null }
        val canUsePreview = thumbnail != null && !isPreviewFailed

        LaunchedEffect(pin) {
            if (pin == ShortcutPin.PINNED) close()
        }

        MftlrsPageInput(
            state = name,
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = {
                viewModel.pin(file, name.text.toString(), canUsePreview && withPreview)
                null
            },
            finish = {},
            onCancel = { close() },
            work = work,
        ) {
            if (thumbnail != null) {
                ShortcutIconChoice(
                    thumbnail = thumbnail,
                    isApk = file.mimeType.isApk,
                    isDirectory = file.mimeType == MimeType.DIRECTORY,
                    withPreview = canUsePreview && withPreview,
                    isPreviewFailed = isPreviewFailed,
                    onWithPreviewChange = { withPreview = it },
                    onPreviewError = { isPreviewFailed = true },
                )
            }
        }
    }
}

// Ярлык — лаунчеру: иконка из превью (ждём не дольше PREVIEW_ICON_TIMEOUT_MILLIS, не пришла — общая, как при ошибке
// превью) и id документа, потом системное «Добавить на главный экран». Своя у записи стека страниц: «Отмена» закрывает
// окно, и чтение превью прерывается
internal class ShortcutPinViewModel : ViewModel() {
    private val _pin = MutableStateFlow(ShortcutPin.IDLE)
    val pin: StateFlow<ShortcutPin> = _pin.asStateFlow()

    // Пустое название — имя файла
    fun pin(file: FileItem, label: String, withPreview: Boolean) {
        if (_pin.value != ShortcutPin.IDLE) return
        _pin.value = ShortcutPin.PINNING
        viewModelScope.launch {
            val documentId = async { loadDocumentId(file) }
            val icon = if (withPreview) {
                withTimeoutOrNull(PREVIEW_ICON_TIMEOUT_MILLIS) { loadShortcutPreviewIcon(application, file) }
                    .also { if (it == null) log.w { "Иконка ярлыка из превью не получена — общая" } }
            } else {
                null
            }
            val shortcutInfo = createShortcutInfo(
                context = application,
                path = file.path,
                mimeType = file.mimeType,
                documentId = withTimeoutOrNull(DOCUMENT_ID_TIMEOUT_MILLIS) { documentId.await() },
                label = label.trim().ifEmpty { file.name },
                icon = icon,
            )
            ShortcutManagerCompat.requestPinShortcut(application, shortcutInfo, null)
            _pin.value = ShortcutPin.PINNED
        }
    }

    // Файл из папки другого приложения: с id ярлык открывает его, не читая всю папку. Обычно id уже в памяти; не узнали —
    // ярлык будет искать файл по имени
    private suspend fun loadDocumentId(file: FileItem): String? {
        if (!file.path.isDocumentPath || file.mimeType == MimeType.DIRECTORY) return null
        return try {
            runInterruptible(Dispatchers.IO) { file.path.documentId }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            log.w(e) { "Id документа для ярлыка не получен" }
            null
        }
    }
}

internal enum class ShortcutPin { IDLE, PINNING, PINNED }

// Два варианта иконки рядом, выбранный — в рамке. Превью не загрузилось — вариант с превью недоступен
@Composable
private fun ShortcutIconChoice(
    thumbnail: Any,
    isApk: Boolean,
    isDirectory: Boolean,
    withPreview: Boolean,
    isPreviewFailed: Boolean,
    onWithPreviewChange: (Boolean) -> Unit,
    onPreviewError: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MFTLRS_BUTTON_GAP),
    ) {
        ShortcutIconOption(
            text = stringResource(R.string.file_list_create_shortcut_with_preview),
            isSelected = withPreview,
            onClick = if (isPreviewFailed) null else ({ onWithPreviewChange(true) }),
            modifier = Modifier
                .weight(1f)
                .alpha(if (isPreviewFailed) MFTLRS_DISABLED_ALPHA else 1f),
        ) {
            if (isPreviewFailed) {
                GenericShortcutIcon(isDirectory)
            } else {
                ThumbnailShortcutIcon(thumbnail, isApk, onPreviewError)
            }
        }
        ShortcutIconOption(
            text = stringResource(R.string.file_list_create_shortcut_without_preview),
            isSelected = !withPreview,
            onClick = { onWithPreviewChange(false) },
            modifier = Modifier.weight(1f),
        ) {
            GenericShortcutIcon(isDirectory)
        }
    }
}

@Composable
private fun ShortcutIconOption(
    text: String,
    isSelected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    MftlrsCard(modifier = modifier, onClick = onClick, isSelected = isSelected) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(OPTION_PADDING),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            icon()
            Spacer(Modifier.height(OPTION_ICON_TEXT_GAP))
            Text(
                text = text,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

// Как ярлык будет выглядеть на рабочем столе: картинка обрезана как адаптивная иконка, APK — иконка приложения как есть
@Composable
private fun ThumbnailShortcutIcon(thumbnail: Any, isApk: Boolean, onError: () -> Unit) {
    val imageLoader = LocalContext.current.imageLoader
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    if (isApk) {
        AsyncImage(
            model = thumbnail,
            contentDescription = null,
            imageLoader = imageLoader,
            modifier = Modifier.size(ICON_PREVIEW_SIZE),
            contentScale = ContentScale.Fit,
            onError = { onError() },
        )
        return
    }
    Box(
        modifier = Modifier
            .size(ICON_PREVIEW_SIZE)
            .clip(MaterialTheme.shapes.large),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = thumbnail,
            contentDescription = null,
            imageLoader = imageLoader,
            modifier = Modifier.requiredSize(ICON_PREVIEW_SIZE * ADAPTIVE_ICON_SCALE),
            placeholder = placeholder,
            contentScale = ContentScale.Crop,
            onError = { onError() },
        )
    }
}

// Общая иконка ярлыка — та же адаптивная иконка, что уходит лаунчеру (mipmap/*_shortcut_icon)
@Composable
private fun GenericShortcutIcon(isDirectory: Boolean) {
    val foregroundRes = if (isDirectory) {
        R.drawable.directory_shortcut_icon_foreground
    } else {
        R.drawable.file_shortcut_icon_foreground
    }
    Box(
        modifier = Modifier
            .size(ICON_PREVIEW_SIZE)
            .clip(MaterialTheme.shapes.large)
            .background(colorResource(R.color.shortcut_icon_background)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(foregroundRes),
            contentDescription = null,
            modifier = Modifier.requiredSize(ICON_PREVIEW_SIZE * ADAPTIVE_ICON_SCALE),
        )
    }
}

@PreviewLightDark
@Composable
private fun CreateShortcutPagePreview() {
    PagePreview(title = stringResource(R.string.file_list_action_create_shortcut), isDialog = false, hasCancel = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("IMG_20261201.jpg"),
            errorRes = null,
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = {},
            onCancel = {},
        ) {
            ShortcutIconChoice(
                thumbnail = R.drawable.file_shortcut_icon_foreground,
                isApk = false,
                isDirectory = false,
                withPreview = true,
                isPreviewFailed = false,
                onWithPreviewChange = {},
                onPreviewError = {},
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun CreateShortcutPageFailedPreview() {
    PagePreview(title = stringResource(R.string.file_list_action_create_shortcut), isDialog = true, hasCancel = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("video.mp4"),
            errorRes = null,
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = {},
            onCancel = {},
        ) {
            ShortcutIconChoice(
                thumbnail = Unit,
                isApk = false,
                isDirectory = false,
                withPreview = false,
                isPreviewFailed = true,
                onWithPreviewChange = {},
                onPreviewError = {},
            )
        }
    }
}
