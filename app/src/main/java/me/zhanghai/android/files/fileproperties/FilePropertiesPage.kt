/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.errorText
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.observeChanges
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.fileproperties.apk.FilePropertiesApkSection
import me.zhanghai.android.files.fileproperties.apk.isApkSectionAvailable
import me.zhanghai.android.files.fileproperties.audio.FilePropertiesAudioSection
import me.zhanghai.android.files.fileproperties.audio.isAudioSectionAvailable
import me.zhanghai.android.files.fileproperties.basic.FilePropertiesBasicItems
import me.zhanghai.android.files.fileproperties.checksum.CHECKSUM_MAIN_ALGORITHMS
import me.zhanghai.android.files.fileproperties.checksum.FilePropertiesChecksumSection
import me.zhanghai.android.files.fileproperties.checksum.FilePropertiesChecksumViewModel
import me.zhanghai.android.files.fileproperties.checksum.isChecksumSectionAvailable
import me.zhanghai.android.files.fileproperties.image.FilePropertiesImageSection
import me.zhanghai.android.files.fileproperties.image.isImageSectionAvailable
import me.zhanghai.android.files.fileproperties.info.FileInfoFormat
import me.zhanghai.android.files.fileproperties.info.FileInfoSection
import me.zhanghai.android.files.fileproperties.info.fileInfoFormat
import me.zhanghai.android.files.fileproperties.permission.FilePropertiesPermissionSection
import me.zhanghai.android.files.fileproperties.permission.isPermissionSectionAvailable
import me.zhanghai.android.files.fileproperties.video.FilePropertiesVideoSection
import me.zhanghai.android.files.fileproperties.video.isVideoSectionAvailable
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.showToast

private val log = Logger("Properties")

// Шире обычного диалога: пути и контрольные суммы длинные
private val FILE_PROPERTIES_DIALOG_WIDTH = 720.dp

// Общая память ещё 10–20 мс после события об удалении отдаёт атрибуты удалённого файла, а других событий уже не будет
private const val CHANGE_READ_DELAY_MILLIS = 200L

// «Свойства» в меню файла и крошки: общие поля, под ними разделы по типу файла, права и контрольные суммы — свёрнуты,
// пока их не раскрыли. Узкое окно — панель снизу на весь экран (FULL); широкое — диалог по содержимому, не выше места
// (BOUNDED). «Перейти» у ссылки — окно закрывается, переход — на главном экране. Окно открывается сразу: file — строка
// файла, если она уже есть (меню файла, крошка из списка родителя), иначе null — файл читается, пока окно открыто.
// isFileFresh — строка из только что показанного списка, не перечитывать; иначе (крошка) — тихо перечитать
@Parcelize
internal data class FilePropertiesPage(
    val path: @WriteWith<ParcelableParceler> Path,
    val file: FileItem?,
    val isFileFresh: Boolean,
) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight =
        if (isWide) MftlrsPageHeight.BOUNDED else MftlrsPageHeight.FULL

    override val dialogWidth: Dp
        get() = FILE_PROPERTIES_DIALOG_WIDTH

    @Composable
    override fun title(): String = stringResource(R.string.file_properties_title_format, path.name)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        FilePropertiesContent(
            path = path,
            file = file,
            isFileFresh = isFileFresh,
            bottomPadding = contentPadding.calculateBottomPadding(),
            openPage = { open(it) },
            onNavigateToSymbolicLinkTarget = { linkFile ->
                close()
                screen.navigateToSymbolicLinkTarget(linkFile)
            },
        )
    }
}

// Набор разделов — по прочитанному файлу; раскрытые и прокрутка — в хранилище записи (переживают переезд панель ↔
// диалог). ViewModel разделов — тоже там: раз загруженное при сворачивании остаётся. Данные разделов и суммы
// перечитываются, когда меняется версия файла (contentVersion); счёт сумм начинается при раскрытии их раздела и
// отменяется при сворачивании. Файла ещё нет — имя и место из пути, значения заготовками, разделов нет; не прочитался
// или его больше нет — причина текстом на месте значений; перечитать не вышло (нет связи, доступа) — значения остаются,
// причина тостом. bottomPadding — место под панелью навигации, куда уходит прокрутка. openPage — страница поверх (права,
// цель ссылки, разрешения APK); вернулись с неё — файл перечитывается: страница могла его изменить
@Composable
private fun FilePropertiesContent(
    path: Path,
    file: FileItem?,
    isFileFresh: Boolean,
    bottomPadding: Dp,
    openPage: (MftlrsPage) -> Unit,
    onNavigateToSymbolicLinkTarget: (FileItem) -> Unit,
) {
    val fileViewModel = viewModel { FilePropertiesFileViewModel(path, file, isFileFresh) }
    val stateful by fileViewModel.state.collectAsStateWithLifecycle() // только пока страница видна: см. isShown в ней
    val checksumViewModel = viewModel { FilePropertiesChecksumViewModel(path) }
    val scrollState = rememberMftlrsPageObject("scroll") { ScrollState(0) }
    var expandedSections by rememberMftlrsPageState("expandedSections") { emptySet<FilePropertiesSectionType>() }
    var isShown by rememberMftlrsPageState("isShown") { false }
    val context = LocalContext.current

    // Страница уходит из композиции, пока поверх другая; первое появление — файл перечитывает сама ViewModel, если надо
    LaunchedEffect(Unit) {
        if (isShown) fileViewModel.reload()
        isShown = true
    }
    LaunchedEffect(stateful) {
        val currentStateful = stateful
        if (currentStateful is Failure && currentStateful.value != null) {
            context.showToast(currentStateful.throwable.errorText(context))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(top = 8.dp, bottom = 8.dp + bottomPadding),
    ) {
        val currentFile = stateful.value
        if (currentFile != null) FilePropertiesThumbnail(currentFile)
        // Один вызов и без файла, и с ним: заготовки общих полей не появляются заново, когда файл пришёл
        FilePropertiesBasicItems(
            path = path,
            file = currentFile,
            error = (stateful as? Failure)?.throwable,
            openPage = openPage,
            onNavigateToSymbolicLinkTarget = onNavigateToSymbolicLinkTarget,
        )
        if (currentFile != null) {
            val format = remember(currentFile) { fileInfoFormat(currentFile) }
            val sections = remember(currentFile, format) { filePropertiesSections(currentFile, format) }
            val isChecksumExpanded = FilePropertiesSectionType.CHECKSUM in expandedSections
            val size = currentFile.attributes.size()
            val fileVersion = currentFile.contentVersion
            LaunchedEffect(isChecksumExpanded, fileVersion) {
                checksumViewModel.setFileVersion(fileVersion)
                if (isChecksumExpanded) {
                    checksumViewModel.calculate(CHECKSUM_MAIN_ALGORITHMS, size, findExpected = true)
                } else {
                    checksumViewModel.cancel()
                }
            }

            sections.forEach { section ->
                val titleRes = if (section == FilePropertiesSectionType.FORMAT) format!!.titleRes else section.titleRes
                FilePropertiesSection(
                    title = stringResource(titleRes),
                    isExpanded = section in expandedSections,
                    onExpandedChange = { isExpanded ->
                        expandedSections = if (isExpanded) expandedSections + section else expandedSections - section
                    },
                ) {
                    when (section) {
                        FilePropertiesSectionType.IMAGE -> FilePropertiesImageSection(currentFile)
                        FilePropertiesSectionType.AUDIO -> FilePropertiesAudioSection(currentFile)
                        FilePropertiesSectionType.VIDEO -> FilePropertiesVideoSection(currentFile)
                        FilePropertiesSectionType.APK -> FilePropertiesApkSection(currentFile, openPage)
                        FilePropertiesSectionType.FORMAT -> FileInfoSection(currentFile, format!!)
                        FilePropertiesSectionType.PERMISSION -> FilePropertiesPermissionSection(currentFile, openPage)
                        FilePropertiesSectionType.CHECKSUM -> FilePropertiesChecksumSection(checksumViewModel, size)
                    }
                }
            }
        }
    }
}

// Порядок — порядок на экране: по типу файла (картинка, звук, видео, APK, остальные форматы — FileInfoFormat, заголовок
// у них свой — titleRes 0), права, суммы
private enum class FilePropertiesSectionType(val titleRes: Int) {
    IMAGE(R.string.file_properties_image),
    AUDIO(R.string.file_properties_audio),
    VIDEO(R.string.file_properties_video),
    APK(R.string.file_properties_apk),
    FORMAT(0),
    PERMISSION(R.string.file_properties_permission),
    CHECKSUM(R.string.file_properties_checksum),
}

// Плейлист M3U и PLS — по MIME audio/*, но звука в нём нет: раздела «Аудио» у него не бывает
private fun filePropertiesSections(file: FileItem, format: FileInfoFormat?): List<FilePropertiesSectionType> =
    buildList {
        if (isImageSectionAvailable(file)) add(FilePropertiesSectionType.IMAGE)
        if (isAudioSectionAvailable(file) && format != FileInfoFormat.PLAYLIST) add(FilePropertiesSectionType.AUDIO)
        if (isVideoSectionAvailable(file)) add(FilePropertiesSectionType.VIDEO)
        if (isApkSectionAvailable(file)) add(FilePropertiesSectionType.APK)
        if (format != null) add(FilePropertiesSectionType.FORMAT)
        if (isPermissionSectionAvailable(file)) add(FilePropertiesSectionType.PERMISSION)
        if (isChecksumSectionAvailable(file)) add(FilePropertiesSectionType.CHECKSUM)
    }

// Файл «Свойств»: пока запись в стеке, следит за ним (одно слежение на страницу) и перечитывает при изменении;
// reload() — вернулись со страницы поверх. Строки файла нет или она не свежая (isFileFresh) — читается сразу. Новое
// изменение прерывает недочитанное. Ошибка чтения: файл на экране уже прочитан (или свежий) — остаётся, ошибка —
// тостом; файла больше нет (владелец, 2026-12-29) или строка из кэша ещё не подтверждена — уходит, ошибка — текстом в
// окне. Был FilePropertiesFileViewModel с FileLiveData из upstream (Hai Zhang, 2019)
private class FilePropertiesFileViewModel(path: Path, file: FileItem?, isFileFresh: Boolean) : ViewModel() {
    private val _state = MutableStateFlow<Stateful<FileItem>>(if (file != null) Success(file) else Loading(null))
    val state: StateFlow<Stateful<FileItem>> = _state.asStateFlow()

    // Приложение свернули или открыли страницу поверх — не показана: оборвавшуюся связь с сервером не восстанавливать
    private val isShown = _state.subscriptionCount
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val reloads = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var isFileConfirmed = file != null && isFileFresh

    init {
        viewModelScope.launch {
            merge(path.observeChanges(isShown).onEach { delay(CHANGE_READ_DELAY_MILLIS) }, reloads)
                .onStart { if (file == null || !isFileFresh) emit(Unit) }
                .collectLatest {
                    val oldFile = _state.value.value
                    _state.value = Loading(oldFile)
                    val startMillis = SystemClock.uptimeMillis()
                    _state.value = try {
                        val loadedFile = runInterruptible(Dispatchers.IO) { path.loadFileItem() }
                        log.d { "Файл прочитан за ${SystemClock.uptimeMillis() - startMillis} мс" }
                        isFileConfirmed = true
                        Success(loadedFile)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.w(e) { "Файл не прочитан: ${path.toLogString()}" }
                        val isGone = e.toFileError().reason == FileErrorReason.NOT_FOUND
                        Failure(if (isFileConfirmed && !isGone) oldFile else null, e)
                    }
                }
        }
    }

    fun reload() {
        reloads.tryEmit(Unit)
    }
}
