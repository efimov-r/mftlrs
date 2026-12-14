/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.format
import me.zhanghai.android.files.file.formatLong
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.fileproperties.FilePropertiesStatefulItems
import me.zhanghai.android.files.fileproperties.FilePropertyAction
import me.zhanghai.android.files.fileproperties.FilePropertyItem
import me.zhanghai.android.files.fileproperties.languageName
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.createViewLocation
import me.zhanghai.android.files.util.startActivitySafe
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val log = Logger("Properties")

// Раздел формата: чтение — при раскрытии, в фоне; свернули до конца чтения — оно отменяется (у архива и текста читается
// весь файл), прочитанное хранится до закрытия «Свойств»
@Composable
internal fun FileInfoSection(file: FileItem, format: FileInfoFormat) {
    val viewModel = viewModel(key = "fileInfo:${format.name}") { FileInfoViewModel(file, format.reader) }
    val stateful by viewModel.state.collectAsState()

    DisposableEffect(viewModel) {
        viewModel.load()
        onDispose { viewModel.cancel() }
    }
    FilePropertiesStatefulItems(stateful) { fields ->
        fields.forEach { InfoFieldItem(it, file) }
    }
}

@Composable
private fun InfoFieldItem(field: InfoField, file: FileItem) {
    val context = LocalContext.current
    FilePropertyItem(
        label = field.label.resolve(),
        text = field.text.resolve(),
        copyText = field.copyText,
        supportingText = field.supportingText?.resolve(),
        errorText = field.errorText?.resolve(),
        isMonospace = field.isMonospace,
        maxLines = field.maxLines,
        action = field.location?.let { (latitude, longitude) ->
            FilePropertyAction(
                R.drawable.map_icon_control_normal_24dp,
                stringResource(R.string.file_properties_media_show_on_map),
            ) {
                context.startActivitySafe(
                    Intent::class.createViewLocation(latitude.toFloat(), longitude.toFloat(), file.path.name)
                )
            }
        },
    )
}

@Composable
internal fun InfoText.resolve(): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (this) {
        is InfoText.Plain -> text
        is InfoText.Res -> {
            val resolvedArgs = args.map { if (it is InfoText) it.resolve() else it }
            stringResource(res, *resolvedArgs.toTypedArray())
        }
        is InfoText.Number -> NumberFormat.getIntegerInstance(locale).format(value)
        is InfoText.Decimal -> {
            val format = NumberFormat.getNumberInstance(locale)
            format.maximumFractionDigits = maxFractionDigits
            format.format(value)
        }
        is InfoText.Size -> bytes.asFileSize().formatHumanReadable(LocalContext.current)
        is InfoText.Time -> instant.formatLong()
        is InfoText.Day -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        is InfoText.Span -> duration.format()
        is InfoText.Language -> languageName(code, locale)
        is InfoText.Plural -> pluralStringResource(res, count, count)
        is InfoText.Join -> {
            val separator = when (separator) {
                InfoSeparator.DOT -> " · "
                InfoSeparator.COMMA -> stringResource(R.string.file_list_subtitle_separator)
                InfoSeparator.DASH -> " — "
                InfoSeparator.LINES -> "\n"
            }
            parts.map { it.resolve() }.joinToString(separator)
        }
    }
}

// Прочитанное — до закрытия «Свойств»; чтение отменяется, если раздел свернули раньше
internal class FileInfoViewModel(private val file: FileItem, private val reader: FileInfoReader) : ViewModel() {
    private val _state = MutableStateFlow<Stateful<List<InfoField>>?>(null)
    val state: StateFlow<Stateful<List<InfoField>>?> = _state.asStateFlow()

    private var job: Job? = null

    fun load() {
        if (_state.value is Success || job?.isActive == true) return
        _state.value = Loading(null)
        job = viewModelScope.launch {
            _state.value = try {
                Success(withContext(Dispatchers.IO) { reader.read(file) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.d(e) { "${reader.javaClass.simpleName}: не прочитан ${file.path.toLogString()}" }
                Failure(null, e)
            }
        }
    }

    fun cancel() {
        if (job?.isActive != true) return
        job?.cancel()
        job = null
        _state.value = null
    }
}
