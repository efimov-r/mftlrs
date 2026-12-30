/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java8.nio.file.Path
import kotlinx.coroutines.runInterruptible
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.provider.archive.ArchiveNameEncoding
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.archiver.toString
import me.zhanghai.android.files.provider.archive.readArchiveNameEncoding
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.settings.ArchiveNameEncodings
import me.zhanghai.android.files.settings.EncodingList
import me.zhanghai.android.files.settings.EncodingOption
import me.zhanghai.android.files.settings.Encodings
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.valueCompat
import java.nio.charset.Charset

private const val SAMPLE_COUNT = 2

private const val DEFAULT = "" // забыть выбор для этого архива

// «Кодировка имён…» в меню архива, в котором она не указана: «По умолчанию» — что получается по настройкам, ниже
// кодировки, у каждой — имена из этой папки. Выбор запоминается для архива (ArchiveNameEncodings), список перечитывает
// FileListViewModel. Архив сейчас извлекается — сначала вопрос
@Parcelize
internal data class ArchiveNameEncodingPage(
    private val directory: @WriteWith<ParcelableParceler> Path,
) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.archive_name_encoding_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val loaded = rememberMftlrsLoad("nameEncoding", Unit) {
            runInterruptible { directory.readArchiveNameEncoding(SAMPLE_COUNT) }
        }
        if (loaded == null || loaded is Loading) return
        val encoding = loaded.value
        if (encoding == null) { // архив за это время заменили или он не читается: что с ним — покажет список
            LaunchedEffect(Unit) { close() }
            return
        }
        val context = LocalContext.current
        val defaultOption = remember(encoding) {
            EncodingOption(
                name = DEFAULT,
                text = context.getString(R.string.archive_name_encoding_default),
                supportingText = defaultSummary(encoding, context),
            )
        }
        val example = remember(encoding) { { name: String -> encoding.sampleNames.toExample(Charset.forName(name)) } }

        EncodingList(selected = encoding.choice ?: DEFAULT, option = defaultOption, example = example) { name ->
            val choice = name.ifEmpty { null }
            when {
                choice == encoding.choice -> close()
                FileJobService.isExtractingFrom(directory.archiveFile) -> {
                    open(ChangeArchiveNameEncodingPage(directory, choice))
                    return@EncodingList false
                }
                else -> {
                    ArchiveNameEncodings.setChoice(directory.archiveFile, choice)
                    close()
                }
            }
            true
        }
    }
}

// «Авто: Кириллица, DOS (CP866)» или кодировка из настроек; под ней — имена
private fun defaultSummary(encoding: ArchiveNameEncoding, context: Context): String {
    val settingsCharset = ArchiveNameEncodings.getCharset(Settings.ARCHIVE_FILE_NAME_ENCODING.valueCompat)
    val charset = settingsCharset ?: encoding.autoCharset
    val label = Encodings.label(charset.name(), context)
    val text = if (settingsCharset == null) context.getString(R.string.encoding_auto_format, label) else label
    return "$text\n${encoding.sampleNames.toExample(charset)}"
}

// Управляющие символы — «�», как и неверные байты: перевод строки разорвал бы пример
private fun List<ByteString>.toExample(charset: Charset): String =
    joinToString(", ") { name ->
        name.toString(charset).map { if (it.isISOControl()) '\uFFFD' else it }.joinToString("")
    }
