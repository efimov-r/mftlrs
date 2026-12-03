/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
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
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.util.Stateful

// Шире обычного диалога: пути и контрольные суммы длинные
private val FILE_PROPERTIES_DIALOG_WIDTH = 720.dp

// «Свойства» в меню файла и крошки: общие поля, под ними разделы по типу файла, права и контрольные суммы — свёрнуты,
// пока их не раскрыли. Узкое окно — панель снизу на весь экран (FULL); широкое — диалог по содержимому, не выше места
// (BOUNDED). «Перейти» у ссылки — окно закрывается, переход — на главном экране
@Parcelize
internal data class FilePropertiesPage(val file: FileItem) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight =
        if (isWide) MftlrsPageHeight.BOUNDED else MftlrsPageHeight.FULL

    override val dialogWidth: Dp
        get() = FILE_PROPERTIES_DIALOG_WIDTH

    @Composable
    override fun title(): String = stringResource(R.string.file_properties_title_format, file.name)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        FilePropertiesContent(
            file = file,
            bottomPadding = contentPadding.calculateBottomPadding(),
            openPage = { open(it) },
            onNavigateToSymbolicLinkTarget = { linkFile ->
                close()
                screen.navigateToSymbolicLinkTarget(linkFile)
            },
        )
    }
}

// Набор разделов — по файлу при открытии; раскрытые и прокрутка — в хранилище записи (переживают переезд панель ↔
// диалог). ViewModel разделов — тоже там: раз загруженное при сворачивании остаётся. Счёт сумм начинается при раскрытии
// их раздела и отменяется при сворачивании. bottomPadding — место под панелью навигации, куда уходит прокрутка.
// openPage — страница поверх (права, цель ссылки, разрешения APK); вернулись с неё — файл перечитывается: страница
// могла его изменить
@Composable
private fun FilePropertiesContent(
    file: FileItem,
    bottomPadding: Dp,
    openPage: (MftlrsPage) -> Unit,
    onNavigateToSymbolicLinkTarget: (FileItem) -> Unit,
) {
    val fileViewModel = viewModel { FilePropertiesFileViewModel(file) }
    val stateful by fileViewModel.fileLiveData.observeAsState()
    val format = remember(file) { fileInfoFormat(file) }
    val sections = remember(file) { filePropertiesSections(file, format) }
    val checksumViewModel = viewModel { FilePropertiesChecksumViewModel(file.path) }
    val scrollState = rememberMftlrsPageObject("scroll") { ScrollState(0) }
    var expandedSections by rememberMftlrsPageState("expandedSections") { emptySet<FilePropertiesSectionType>() }
    var isShown by rememberMftlrsPageState("isShown") { false }

    // Страница уходит из композиции, пока поверх другая; первое появление — файл уже свежий
    LaunchedEffect(Unit) {
        if (isShown) fileViewModel.reload()
        isShown = true
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(top = 8.dp, bottom = 8.dp + bottomPadding),
    ) {
        FilePropertiesStatefulItems(stateful) { currentFile ->
            val isChecksumExpanded = FilePropertiesSectionType.CHECKSUM in expandedSections
            val size = currentFile.attributes.size()
            val fileVersion = size to currentFile.attributes.lastModifiedTime()
            LaunchedEffect(isChecksumExpanded, fileVersion) {
                checksumViewModel.setFileVersion(fileVersion)
                if (isChecksumExpanded) {
                    checksumViewModel.calculate(CHECKSUM_MAIN_ALGORITHMS, size, findExpected = true)
                } else {
                    checksumViewModel.cancel()
                }
            }

            FilePropertiesBasicItems(currentFile, openPage, onNavigateToSymbolicLinkTarget)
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
                        FilePropertiesSectionType.IMAGE -> FilePropertiesImageSection(file)
                        FilePropertiesSectionType.AUDIO -> FilePropertiesAudioSection(file)
                        FilePropertiesSectionType.VIDEO -> FilePropertiesVideoSection(file)
                        FilePropertiesSectionType.APK -> FilePropertiesApkSection(file, openPage)
                        FilePropertiesSectionType.FORMAT -> FileInfoSection(file, format!!)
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

// Файл «Свойств» и слежение за ним, пока запись в стеке; снята — слежение закрывается. Был отдельный
// FilePropertiesFileViewModel из upstream (Hai Zhang, 2019)
private class FilePropertiesFileViewModel(file: FileItem) : ViewModel() {
    private val _fileLiveData = FileLiveData(file)
    val fileLiveData: LiveData<Stateful<FileItem>>
        get() = _fileLiveData

    fun reload() {
        _fileLiveData.loadValue()
    }

    override fun onCleared() {
        _fileLiveData.close()
    }
}
