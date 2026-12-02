/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.fileproperties.apk.FilePropertiesApkTab
import me.zhanghai.android.files.fileproperties.apk.isApkTabAvailable
import me.zhanghai.android.files.fileproperties.audio.FilePropertiesAudioTab
import me.zhanghai.android.files.fileproperties.audio.isAudioTabAvailable
import me.zhanghai.android.files.fileproperties.basic.FilePropertiesBasicTab
import me.zhanghai.android.files.fileproperties.checksum.FilePropertiesChecksumTab
import me.zhanghai.android.files.fileproperties.checksum.isChecksumTabAvailable
import me.zhanghai.android.files.fileproperties.image.FilePropertiesImageTab
import me.zhanghai.android.files.fileproperties.image.isImageTabAvailable
import me.zhanghai.android.files.fileproperties.permission.FilePropertiesPermissionTab
import me.zhanghai.android.files.fileproperties.permission.isPermissionTabAvailable
import me.zhanghai.android.files.fileproperties.video.FilePropertiesVideoTab
import me.zhanghai.android.files.fileproperties.video.isVideoTabAvailable
import me.zhanghai.android.files.ui.compose.mftlrsPressFade
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState

// Шире обычного диалога: пути и контрольные суммы длинные
private val FILE_PROPERTIES_DIALOG_WIDTH = 720.dp

// «Свойства» в меню файла и крошки: вкладки по типу файла, ViewModel вкладок — в хранилище записи, пока окно открыто.
// Вкладка загружает данные, когда её впервые открыли (как фрагменты в ViewPager). Узкое окно — панель снизу на весь
// экран (FULL); широкое — диалог по высоте открытой вкладки, не выше места (BOUNDED), высота меняется плавно. «Перейти» у
// ссылки — окно закрывается, переход — на главном экране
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
        FilePropertiesTabs(
            file = file,
            isWide = isWide,
            bottomPadding = contentPadding.calculateBottomPadding(),
            onNavigateToSymbolicLinkTarget = { linkFile ->
                close()
                screen.navigateToSymbolicLinkTarget(linkFile)
            },
        )
    }
}

// Строка вкладок на месте, под ней — страницы вкладок, прокрутка у каждой своя. isWide — высота по открытой вкладке
// (плавно), иначе на всё место; bottomPadding — место под панелью навигации, куда уходит прокрутка вкладки
@Composable
private fun FilePropertiesTabs(
    file: FileItem,
    isWide: Boolean,
    bottomPadding: Dp,
    onNavigateToSymbolicLinkTarget: (FileItem) -> Unit,
) {
    val fileViewModel = viewModel { FilePropertiesFileViewModel(file) }
    val tabs = remember(file) { filePropertiesTabs(file) }
    // В хранилище записи: открытая вкладка переживает переезд панель ↔ диалог
    val pagerState = rememberMftlrsPageObject("pager") { PagerState { tabs.size } }
    val coroutineScope = rememberCoroutineScope()
    var openedPages by rememberMftlrsPageState("openedPages") { 1 } // битовая маска

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { openedPages = openedPages or (1 shl it) }
    }

    Column(modifier = if (isWide) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().fillMaxHeight()) {
        Box {
            HorizontalDivider(Modifier.align(Alignment.BottomStart))
            PrimaryScrollableTabRow(
                selectedTabIndex = pagerState.currentPage,
                containerColor = Color.Transparent, // фон окна, а не полоса своего цвета
                edgePadding = 8.dp,
                divider = {},
            ) {
                tabs.forEachIndexed { index, tab ->
                    PropertiesTab(
                        titleRes = tab.titleRes,
                        isSelected = index == pagerState.currentPage,
                        onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                    )
                }
            }
        }
        CompositionLocalProvider(LocalFilePropertiesBottomPadding provides bottomPadding) {
            HorizontalPager(
                state = pagerState,
                modifier = if (isWide) {
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .animateContentSize()
                } else {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                },
                beyondViewportPageCount = tabs.size - 1, // как offscreenPageLimit: подсчёт папки не начинается заново
                verticalAlignment = Alignment.Top,
            ) { page ->
                if (openedPages and (1 shl page) == 0) return@HorizontalPager
                when (tabs[page]) {
                    FilePropertiesTabType.BASIC -> FilePropertiesBasicTab(
                        viewModel = fileViewModel,
                        onNavigateToSymbolicLinkTarget = onNavigateToSymbolicLinkTarget,
                    )
                    FilePropertiesTabType.PERMISSION -> FilePropertiesPermissionTab(fileViewModel)
                    FilePropertiesTabType.IMAGE -> FilePropertiesImageTab(file)
                    FilePropertiesTabType.AUDIO -> FilePropertiesAudioTab(file)
                    FilePropertiesTabType.VIDEO -> FilePropertiesVideoTab(file)
                    FilePropertiesTabType.APK -> FilePropertiesApkTab(file)
                    FilePropertiesTabType.CHECKSUM -> FilePropertiesChecksumTab(file)
                }
            }
        }
    }
}

// Вкладка: текст без фона — при нажатии бледнеет (ui/compose/MftlrsPress.kt)
@Composable
private fun PropertiesTab(
    @StringRes titleRes: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Tab(
        selected = isSelected,
        onClick = onClick,
        modifier = Modifier.indication(interactionSource, mftlrsPressFade(RectangleShape)),
        text = { Text(stringResource(titleRes)) },
        interactionSource = interactionSource,
    )
}

private enum class FilePropertiesTabType(@StringRes val titleRes: Int) {
    BASIC(R.string.file_properties_basic),
    PERMISSION(R.string.file_properties_permission),
    IMAGE(R.string.file_properties_image),
    AUDIO(R.string.file_properties_audio),
    VIDEO(R.string.file_properties_video),
    APK(R.string.file_properties_apk),
    CHECKSUM(R.string.file_properties_checksum),
}

private fun filePropertiesTabs(file: FileItem): List<FilePropertiesTabType> =
    buildList {
        add(FilePropertiesTabType.BASIC)
        if (isPermissionTabAvailable(file)) add(FilePropertiesTabType.PERMISSION)
        if (isImageTabAvailable(file)) add(FilePropertiesTabType.IMAGE)
        if (isAudioTabAvailable(file)) add(FilePropertiesTabType.AUDIO)
        if (isVideoTabAvailable(file)) add(FilePropertiesTabType.VIDEO)
        if (isApkTabAvailable(file)) add(FilePropertiesTabType.APK)
        if (isChecksumTabAvailable(file)) add(FilePropertiesTabType.CHECKSUM)
    }
