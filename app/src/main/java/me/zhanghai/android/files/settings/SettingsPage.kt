/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.text.ListFormatter
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.text.TextUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.LocaleConfigCompat
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.navigation.NavigationRootMapLiveData
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.provider.root.LibSuFileServiceLauncher
import me.zhanghai.android.files.provider.root.ShizukuFileServiceLauncher
import me.zhanghai.android.files.provider.root.closedFolderAccessOptions
import me.zhanghai.android.files.storage.StorageListPage
import me.zhanghai.android.files.terminal.Termux
import me.zhanghai.android.files.ui.compose.MftlrsGroupHeader
import me.zhanghai.android.files.ui.compose.MftlrsNavigationArrow
import me.zhanghai.android.files.ui.compose.MftlrsNavigationRow
import me.zhanghai.android.files.ui.compose.MftlrsSelectRow
import me.zhanghai.android.files.ui.compose.MftlrsSwitchRow
import me.zhanghai.android.files.ui.compose.MftlrsTextRow
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.night.NightMode
import me.zhanghai.android.files.ui.theme.night.NightModeHelper
import me.zhanghai.android.files.util.createAppNotificationSettings
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.toList
import me.zhanghai.android.files.util.valueCompat
import java.util.Locale

private val BOTTOM_PADDING = 8.dp

// Обрезка имени: TruncateAt.END_SMALL скрыт и в списке не показывается
private val FILE_NAME_ELLIPSIZES = listOf(
    TextUtils.TruncateAt.START,
    TextUtils.TruncateAt.MIDDLE,
    TextUtils.TruncateAt.END,
    TextUtils.TruncateAt.MARQUEE,
)

// Настройки — страница стека мест главного экрана и единственная страница SettingsActivity (вход извне). FULL,
// прокрутка своя. Значения читаются из Settings и пишутся туда сразу
@Parcelize
internal data object SettingsPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.settings_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val activity = requireNotNull(LocalActivity.current)
        val scrollState = rememberMftlrsPageObject("scroll") { ScrollState(0) } // переживает переезд панель ↔ диалог

        // Разрешения, Termux и язык (Android 13+) меняют в других приложениях — перечитать при возврате. Не при первом
        // показе: уже прочитано, а запросы к системе — лишние миллисекунды во втором кадре сдвига
        var returnCount by remember { mutableIntStateOf(0) }
        var wasPaused by remember { mutableStateOf(false) }
        LifecycleResumeEffect(Unit) {
            if (wasPaused) returnCount++
            onPauseOrDispose { wasPaused = true }
        }
        LaunchedEffect(Unit) { Encodings.loadForFileNames() } // заранее, в фоне: страница кодировок откроется сразу со списком
        val closedFolderAccess by Settings.CLOSED_FOLDER_ACCESS.observeAsState(Settings.CLOSED_FOLDER_ACCESS.valueCompat)
        val closedFolderState by ClosedFolders.state.collectAsState()
        val recommendations = remember(returnCount, closedFolderAccess, closedFolderState) { readRecommendations(context) }
        val closedFolderAccessOptions = remember(returnCount, closedFolderAccess) {
            closedFolderAccessOptions(
                closedFolderAccess, ShizukuFileServiceLauncher.status, LibSuFileServiceLauncher.isSuPresent
            )
        }
        val locale = remember(returnCount) { applicationLocaleTag }
        val localeOptions = remember { if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) supportedLocaleTags(context) else null }

        val nightMode by Settings.NIGHT_MODE.observeAsState(Settings.NIGHT_MODE.valueCompat)
        val fileNameEllipsize by Settings.FILE_NAME_ELLIPSIZE.observeAsState(Settings.FILE_NAME_ELLIPSIZE.valueCompat)
        val defaultDirectory by Settings.FILE_LIST_DEFAULT_DIRECTORY.observeAsState(
            Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat
        )
        val navigationRoots by NavigationRootMapLiveData.observeAsState(NavigationRootMapLiveData.valueCompat)
        val storages by Settings.STORAGES.observeAsState(Settings.STORAGES.valueCompat)
        val standardDirectories by StandardDirectoriesLiveData.observeAsState(StandardDirectoriesLiveData.valueCompat)
        val bookmarkDirectories by Settings.BOOKMARK_DIRECTORIES.observeAsState(Settings.BOOKMARK_DIRECTORIES.valueCompat)
        val archiveEncoding by Settings.ARCHIVE_FILE_NAME_ENCODING.observeAsState(
            Settings.ARCHIVE_FILE_NAME_ENCODING.valueCompat
        )
        val openApkDefaultAction by Settings.OPEN_APK_DEFAULT_ACTION.observeAsState(
            Settings.OPEN_APK_DEFAULT_ACTION.valueCompat
        )
        val isReadRemoteFilesForThumbnail by Settings.READ_REMOTE_FILES_FOR_THUMBNAIL.observeAsState(
            Settings.READ_REMOTE_FILES_FOR_THUMBNAIL.valueCompat
        )
        val isFolderSwipe by Settings.FILE_LIST_FOLDER_SWIPE.observeAsState(Settings.FILE_LIST_FOLDER_SWIPE.valueCompat)
        val pickStartDirectory by Settings.PICK_START_DIRECTORY.observeAsState(Settings.PICK_START_DIRECTORY.valueCompat)
        val rootBackActionNarrow by Settings.ROOT_BACK_ACTION_NARROW.observeAsState(
            Settings.ROOT_BACK_ACTION_NARROW.valueCompat
        )
        val rootBackActionWide by Settings.ROOT_BACK_ACTION_WIDE.observeAsState(
            Settings.ROOT_BACK_ACTION_WIDE.valueCompat
        )

        val pickDefaultDirectoryLauncher = rememberLauncherForActivityResult(FileListActivity.OpenDirectoryContract()) {
            if (it != null) Settings.FILE_LIST_DEFAULT_DIRECTORY.putValue(it)
        }
        val requestTermuxPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            // Android больше не показывает окно (два отказа) — разрешение mftlrs в «О приложении»
            if (!isGranted && !activity.shouldShowRequestPermissionRationale(Termux.PERMISSION_RUN_COMMAND)) {
                context.startActivitySafe(createAppDetailsIntent(context))
            }
        }

        val state = SettingsUiState(
            recommendations = recommendations,
            locale = locale,
            localeOptions = localeOptions,
            nightMode = nightMode,
            fileNameEllipsize = fileNameEllipsize,
            defaultDirectoryText = navigationRoots[defaultDirectory]?.getName(context)
                ?: defaultDirectory.toUserFriendlyString(),
            storagesText = listText(
                storages.filter { it.isVisible }.map { it.getName(context) },
                stringResource(R.string.settings_storages_summary_empty),
            ),
            standardDirectoriesText = listText(
                standardDirectories.filter { it.isEnabled }.map { it.getTitle(context) },
                stringResource(R.string.settings_standard_directories_summary_empty),
            ),
            bookmarkDirectoriesText = listText(
                bookmarkDirectories.map { it.getName(context) },
                stringResource(R.string.settings_bookmark_directories_summary_empty),
            ),
            closedFolderAccess = closedFolderAccess,
            closedFolderAccessOptions = closedFolderAccessOptions,
            archiveEncodingText = remember(archiveEncoding) {
                val encoding = ArchiveNameEncodings.getEffectiveEncoding(archiveEncoding)
                if (encoding == ArchiveNameEncodings.AUTO) {
                    context.getString(R.string.encoding_auto)
                } else {
                    Encodings.label(encoding, context)
                }
            },
            openApkDefaultAction = openApkDefaultAction,
            isReadRemoteFilesForThumbnail = isReadRemoteFilesForThumbnail,
            isFolderSwipe = isFolderSwipe,
            pickStartDirectory = pickStartDirectory,
            rootBackActionNarrow = rootBackActionNarrow,
            rootBackActionWide = rootBackActionWide,
        )

        SettingsPageContent(
            state = state,
            scrollState = scrollState,
            bottomInset = contentPadding.calculateBottomPadding(),
            onAction = { action ->
                when (action) {
                    is SettingsAction.OpenRecommendation -> when (action.recommendation) {
                        SettingsRecommendation.NOTIFICATION_PERMISSION ->
                            context.startActivitySafe(Intent::class.createAppNotificationSettings())
                        SettingsRecommendation.BACKGROUND_WORK -> context.startActivitySafe(createAppDetailsIntent(context))
                        SettingsRecommendation.BACKGROUND_WORK_APP_SAVING -> BackgroundWork.openAppSaving(context)
                        SettingsRecommendation.TERMUX_INSTALL -> context.startActivitySafe(Termux.createInstallIntent())
                        SettingsRecommendation.TERMUX_PERMISSION ->
                            requestTermuxPermissionLauncher.launch(Termux.PERMISSION_RUN_COMMAND)
                        SettingsRecommendation.TERMUX_STORAGE ->
                            Termux.openWithCommand(Termux.SETUP_STORAGE_COMMAND, R.string.termux_command_copied, context)
                        SettingsRecommendation.TERMUX_EXTERNAL_APPS -> Termux.openWithCommand(
                            Termux.ALLOW_EXTERNAL_APPS_COMMAND, R.string.termux_command_copied, context
                        )
                        SettingsRecommendation.SHIZUKU_INSTALL ->
                            context.startActivitySafe(ShizukuFileServiceLauncher.createInstallIntent())
                        SettingsRecommendation.SHIZUKU_ENABLE -> changeClosedFolderAccess(ClosedFolderAccess.SHIZUKU)
                        SettingsRecommendation.SHIZUKU_START ->
                            context.startActivitySafe(ShizukuFileServiceLauncher.createOpenIntent())
                    }
                    // Системный выбор языка лучше знает языки, чем свой список
                    SettingsAction.OpenLocaleSettings -> context.startActivitySafe(
                        Intent(AndroidSettings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                    is SettingsAction.SetLocale -> AppCompatDelegate.setApplicationLocales(
                        if (action.tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(action.tag)
                    )
                    is SettingsAction.SetNightMode -> {
                        Settings.NIGHT_MODE.putValue(action.nightMode)
                        NightModeHelper.sync() // пересоздаёт Activity, страница остаётся
                    }
                    is SettingsAction.SetFileNameEllipsize -> Settings.FILE_NAME_ELLIPSIZE.putValue(action.ellipsize)
                    SettingsAction.PickDefaultDirectory -> pickDefaultDirectoryLauncher.launch(defaultDirectory)
                    SettingsAction.OpenStorages -> open(StorageListPage)
                    SettingsAction.OpenStandardDirectories ->
                        context.startActivitySafe(StandardDirectoryListActivity::class.createIntent())
                    SettingsAction.OpenBookmarkDirectories ->
                        context.startActivitySafe(BookmarkDirectoryListActivity::class.createIntent())
                    is SettingsAction.SetClosedFolderAccess -> changeClosedFolderAccess(action.access)
                    SettingsAction.OpenArchiveEncoding -> open(ArchiveEncodingPage)
                    is SettingsAction.SetOpenApkDefaultAction -> Settings.OPEN_APK_DEFAULT_ACTION.putValue(action.action)
                    is SettingsAction.SetReadRemoteFilesForThumbnail ->
                        Settings.READ_REMOTE_FILES_FOR_THUMBNAIL.putValue(action.isEnabled)
                    is SettingsAction.SetFolderSwipe -> Settings.FILE_LIST_FOLDER_SWIPE.putValue(action.isEnabled)
                    is SettingsAction.SetPickStartDirectory -> Settings.PICK_START_DIRECTORY.putValue(action.value)
                    is SettingsAction.SetRootBackAction -> if (action.isWide) {
                        Settings.ROOT_BACK_ACTION_WIDE.putValue(action.action)
                    } else {
                        Settings.ROOT_BACK_ACTION_NARROW.putValue(action.action)
                    }
                }
            },
        )
    }

    // Смена во время файловых операций может их сломать — сначала вопрос
    private fun MftlrsPageScope.changeClosedFolderAccess(access: ClosedFolderAccess) {
        if (FileJobService.runningJobCount > 0) {
            open(ChangeClosedFolderAccessPage(access))
        } else {
            ClosedFolders.changeAccess(access)
        }
    }
}

// Пункты «Рекомендаций»: каждый виден, пока его шаг не сделан. Работа в фоне — один из двух, по телефону
// (BackgroundWork). Shizuku — один из трёх (shizukuRecommendation). Termux не установлен — «Установить», установлен —
// шаги настройки
internal enum class SettingsRecommendation(@StringRes val titleRes: Int) {
    NOTIFICATION_PERMISSION(R.string.settings_notification_permission_title),
    BACKGROUND_WORK(R.string.settings_background_work_title),
    BACKGROUND_WORK_APP_SAVING(R.string.settings_background_work_title),
    SHIZUKU_INSTALL(R.string.settings_shizuku_install_title),
    SHIZUKU_ENABLE(R.string.settings_shizuku_enable_title),
    SHIZUKU_START(R.string.settings_shizuku_start_title),
    TERMUX_INSTALL(R.string.settings_termux_install_title),
    TERMUX_PERMISSION(R.string.settings_termux_permission_title),
    TERMUX_STORAGE(R.string.settings_termux_storage_title),
    TERMUX_EXTERNAL_APPS(R.string.settings_termux_external_apps_title),
}

// Что показывает страница: значения — готовыми строками или enum, язык — тегом ("" — системный)
internal data class SettingsUiState(
    val recommendations: List<SettingsRecommendation>,
    val locale: String,
    val localeOptions: List<String>?, // до Android 13 — свой список, с 13 — системный экран (null)
    val nightMode: NightMode,
    val fileNameEllipsize: TextUtils.TruncateAt,
    val defaultDirectoryText: String,
    val storagesText: String,
    val standardDirectoriesText: String,
    val bookmarkDirectoriesText: String,
    val closedFolderAccess: ClosedFolderAccess,
    val closedFolderAccessOptions: List<ClosedFolderAccess>, // один — выбирать не из чего, строки нет
    val archiveEncodingText: String,
    val openApkDefaultAction: OpenApkDefaultAction,
    val isReadRemoteFilesForThumbnail: Boolean,
    val isFolderSwipe: Boolean,
    val pickStartDirectory: PickStartDirectory,
    val rootBackActionNarrow: RootBackAction,
    val rootBackActionWide: RootBackAction,
)

internal sealed interface SettingsAction {
    data class OpenRecommendation(val recommendation: SettingsRecommendation) : SettingsAction
    data object OpenLocaleSettings : SettingsAction
    data class SetLocale(val tag: String) : SettingsAction
    data class SetNightMode(val nightMode: NightMode) : SettingsAction
    data class SetFileNameEllipsize(val ellipsize: TextUtils.TruncateAt) : SettingsAction
    data object PickDefaultDirectory : SettingsAction
    data object OpenStorages : SettingsAction
    data object OpenStandardDirectories : SettingsAction
    data object OpenBookmarkDirectories : SettingsAction
    data class SetClosedFolderAccess(val access: ClosedFolderAccess) : SettingsAction
    data object OpenArchiveEncoding : SettingsAction
    data class SetOpenApkDefaultAction(val action: OpenApkDefaultAction) : SettingsAction
    data class SetReadRemoteFilesForThumbnail(val isEnabled: Boolean) : SettingsAction
    data class SetFolderSwipe(val isEnabled: Boolean) : SettingsAction
    data class SetPickStartDirectory(val value: PickStartDirectory) : SettingsAction
    data class SetRootBackAction(val isWide: Boolean, val action: RootBackAction) : SettingsAction
}

@Composable
private fun SettingsPageContent(
    state: SettingsUiState,
    scrollState: ScrollState,
    bottomInset: Dp, // под панель навигации: прокрутка уходит под неё
    onAction: (SettingsAction) -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = BOTTOM_PADDING + bottomInset),
    ) {
        // Рекомендации — только если есть что сделать
        val hasRecommendations = state.recommendations.isNotEmpty()
        if (hasRecommendations) {
            MftlrsGroupHeader(stringResource(R.string.settings_recommendations_title), hasDivider = false)
            for (recommendation in state.recommendations) {
                MftlrsTextRow(
                    text = stringResource(recommendation.titleRes),
                    onClick = { onAction(SettingsAction.OpenRecommendation(recommendation)) },
                    supportingText = recommendationSummary(recommendation),
                )
            }
        }

        MftlrsGroupHeader(stringResource(R.string.settings_interface_title), hasDivider = hasRecommendations)
        val localeTitle = stringResource(R.string.settings_locale_title)
        if (state.localeOptions != null) {
            MftlrsSelectRow(
                text = localeTitle,
                options = state.localeOptions,
                selected = state.locale,
                label = { localeName(it, context) },
                onSelect = { onAction(SettingsAction.SetLocale(it)) },
            )
        } else {
            MftlrsNavigationRow(localeTitle, localeName(state.locale, context)) {
                onAction(SettingsAction.OpenLocaleSettings)
            }
        }
        val nightModeLabels = stringArrayResource(R.array.settings_night_mode_entries)
        MftlrsSelectRow(
            text = stringResource(R.string.settings_night_mode_title),
            options = NightMode.entries,
            selected = state.nightMode,
            label = { nightModeLabels[it.ordinal] },
            onSelect = { onAction(SettingsAction.SetNightMode(it)) },
        )
        val ellipsizeLabels = stringArrayResource(R.array.settings_file_name_ellipsize_entries)
        MftlrsSelectRow(
            text = stringResource(R.string.settings_file_name_ellipsize_title),
            options = FILE_NAME_ELLIPSIZES,
            selected = state.fileNameEllipsize,
            label = { ellipsizeLabels[it.ordinal] },
            onSelect = { onAction(SettingsAction.SetFileNameEllipsize(it)) },
        )
        MftlrsSwitchRow(
            text = stringResource(R.string.settings_folder_swipe_title),
            isChecked = state.isFolderSwipe,
            supportingText = stringResource(R.string.settings_folder_swipe_summary),
            onCheckedChange = { onAction(SettingsAction.SetFolderSwipe(it)) },
        )

        MftlrsGroupHeader(stringResource(R.string.settings_behavior_title))
        MftlrsNavigationRow(stringResource(R.string.settings_default_directory_title), state.defaultDirectoryText) {
            onAction(SettingsAction.PickDefaultDirectory)
        }
        val pickStartLabels = stringArrayResource(R.array.settings_pick_start_directory_entries)
        MftlrsSelectRow(
            text = stringResource(R.string.settings_pick_start_directory_title),
            options = PickStartDirectory.entries,
            selected = state.pickStartDirectory,
            label = { pickStartLabels[it.ordinal] },
            onSelect = { onAction(SettingsAction.SetPickStartDirectory(it)) },
        )
        MftlrsNavigationRow(stringResource(R.string.settings_storages_title), state.storagesText) {
            onAction(SettingsAction.OpenStorages)
        }
        MftlrsNavigationRow(stringResource(R.string.settings_standard_directories_title), state.standardDirectoriesText) {
            onAction(SettingsAction.OpenStandardDirectories)
        }
        MftlrsNavigationRow(stringResource(R.string.settings_bookmark_directories_title), state.bookmarkDirectoriesText) {
            onAction(SettingsAction.OpenBookmarkDirectories)
        }
        if (state.closedFolderAccessOptions.size > 1) {
            MftlrsSelectRow(
                text = stringResource(R.string.settings_closed_folder_access_title),
                options = state.closedFolderAccessOptions,
                selected = state.closedFolderAccess,
                label = { closedFolderAccessText(it) },
                onSelect = { onAction(SettingsAction.SetClosedFolderAccess(it)) },
            )
        }
        MftlrsTextRow(
            text = stringResource(R.string.settings_archive_file_name_encoding_title),
            onClick = { onAction(SettingsAction.OpenArchiveEncoding) },
            supportingText = state.archiveEncodingText + "\n" +
                stringResource(R.string.settings_archive_file_name_encoding_summary),
            trailing = { MftlrsNavigationArrow() },
        )
        val openApkLabels = stringArrayResource(R.array.settings_open_apk_default_action_entries)
        MftlrsSelectRow(
            text = stringResource(R.string.settings_open_apk_default_action_title),
            options = OpenApkDefaultAction.entries,
            selected = state.openApkDefaultAction,
            label = { openApkLabels[it.ordinal] },
            onSelect = { onAction(SettingsAction.SetOpenApkDefaultAction(it)) },
        )
        MftlrsSwitchRow(
            text = stringResource(R.string.settings_read_remote_files_for_thumbnail_title),
            isChecked = state.isReadRemoteFilesForThumbnail,
            onCheckedChange = { onAction(SettingsAction.SetReadRemoteFilesForThumbnail(it)) },
        )

        MftlrsGroupHeader(stringResource(R.string.settings_root_back_action_title))
        val rootBackLabels = stringArrayResource(R.array.settings_root_back_action_entries)
        MftlrsSelectRow(
            text = stringResource(R.string.settings_root_back_action_narrow_title),
            options = RootBackAction.entries,
            selected = state.rootBackActionNarrow,
            label = { rootBackLabels[it.ordinal] },
            onSelect = { onAction(SettingsAction.SetRootBackAction(isWide = false, action = it)) },
        )
        MftlrsSelectRow(
            text = stringResource(R.string.settings_root_back_action_wide_title),
            options = RootBackAction.entries,
            selected = state.rootBackActionWide,
            label = { rootBackLabels[it.ordinal] },
            onSelect = { onAction(SettingsAction.SetRootBackAction(isWide = true, action = it)) },
        )
    }
}

@Composable
private fun closedFolderAccessText(access: ClosedFolderAccess): String =
    stringResource(
        when (access) {
            ClosedFolderAccess.ORDINARY -> R.string.settings_closed_folder_access_ordinary
            ClosedFolderAccess.SHIZUKU -> R.string.closed_folders_shizuku
            ClosedFolderAccess.ROOT -> R.string.closed_folders_root
        }
    )

// Пояснение пункта; у уведомлений — тот же текст, что в окне объяснения, и что сделать
@Composable
private fun recommendationSummary(recommendation: SettingsRecommendation): String =
    when (recommendation) {
        SettingsRecommendation.NOTIFICATION_PERMISSION -> stringResource(R.string.permission_notification_message) +
            "\n\n" + stringResource(R.string.settings_notification_permission_summary)
        SettingsRecommendation.BACKGROUND_WORK -> stringResource(R.string.settings_background_work_message) +
            "\n\n" + stringResource(R.string.settings_background_work_summary)
        SettingsRecommendation.BACKGROUND_WORK_APP_SAVING -> stringResource(R.string.settings_background_work_message) +
            "\n\n" + stringResource(R.string.settings_background_work_app_saving_summary)
        SettingsRecommendation.SHIZUKU_INSTALL -> stringResource(R.string.settings_shizuku_install_summary)
        SettingsRecommendation.SHIZUKU_ENABLE -> stringResource(R.string.settings_shizuku_enable_summary)
        SettingsRecommendation.SHIZUKU_START -> stringResource(R.string.settings_shizuku_start_summary)
        SettingsRecommendation.TERMUX_INSTALL -> stringResource(R.string.settings_termux_install_summary)
        SettingsRecommendation.TERMUX_PERMISSION -> stringResource(R.string.settings_termux_permission_summary)
        SettingsRecommendation.TERMUX_STORAGE -> stringResource(R.string.settings_termux_storage_summary)
        SettingsRecommendation.TERMUX_EXTERNAL_APPS -> stringResource(R.string.settings_termux_external_apps_summary)
    }

private fun createAppDetailsIntent(context: Context): Intent =
    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

private fun readRecommendations(context: Context): List<SettingsRecommendation> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
        add(SettingsRecommendation.NOTIFICATION_PERMISSION)
    }
    BackgroundWork.recommendation?.let { add(it) }
    shizukuRecommendation(
        Settings.CLOSED_FOLDER_ACCESS.valueCompat, ShizukuFileServiceLauncher.status, LibSuFileServiceLauncher.isSuPresent
    )?.let { add(it) }
    if (!Termux.isInstalled) {
        add(SettingsRecommendation.TERMUX_INSTALL)
    } else {
        if (!Termux.hasRunCommandPermission) add(SettingsRecommendation.TERMUX_PERMISSION)
        if (!Termux.hasStorageAccess) add(SettingsRecommendation.TERMUX_STORAGE)
        if (!Termux.isExternalAppsAccepted) add(SettingsRecommendation.TERMUX_EXTERNAL_APPS)
    }
}

// Язык приложения тегом; "" — как в системе
private val applicationLocaleTag: String
    get() = LocaleManagerCompat.getApplicationLocales(application).toList().firstOrNull()?.toLanguageTag() ?: ""

private fun supportedLocaleTags(context: Context): List<String> =
    listOf("") + LocaleConfigCompat(context).supportedLocales!!.toList()
        .map { it.toLanguageTag() }
        .sorted()

// Название языка на нём самом, с заглавной буквы
private fun localeName(tag: String, context: Context): String {
    if (tag.isEmpty()) return context.getString(R.string.system_default)

    val locale = Locale.forLanguageTag(tag)
    return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
}

private fun listText(names: List<String>, emptyText: String): String =
    if (names.isNotEmpty()) ListFormatter.getInstance().format(names) else emptyText

private val PREVIEW_STATE = SettingsUiState(
    recommendations = listOf(SettingsRecommendation.BACKGROUND_WORK, SettingsRecommendation.TERMUX_INSTALL),
    locale = "",
    localeOptions = null,
    nightMode = NightMode.FOLLOW_SYSTEM,
    fileNameEllipsize = TextUtils.TruncateAt.MIDDLE,
    defaultDirectoryText = "Внутренняя память",
    storagesText = "Корневая папка, Внутренняя память",
    standardDirectoriesText = "Камера, Документы, Загрузки, Фильмы, Музыка, Изображения",
    bookmarkDirectoriesText = "Скриншоты",
    closedFolderAccess = ClosedFolderAccess.SHIZUKU,
    closedFolderAccessOptions = listOf(ClosedFolderAccess.ORDINARY, ClosedFolderAccess.SHIZUKU),
    archiveEncodingText = "Авто",
    openApkDefaultAction = OpenApkDefaultAction.ASK,
    isReadRemoteFilesForThumbnail = true,
    isFolderSwipe = false,
    pickStartDirectory = PickStartDirectory.SUGGESTED,
    rootBackActionNarrow = RootBackAction.ASK,
    rootBackActionWide = RootBackAction.ASK,
)

// Панель снизу: под «Местами», с «←»
@PreviewLightDark
@Composable
private fun SettingsPageSheetPreview() {
    PagePreview(title = stringResource(R.string.settings_title), isDialog = false, hasBack = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            SettingsPageContent(PREVIEW_STATE, rememberScrollState(), 0.dp) {}
        }
    }
}

// Диалог поверх панели мест слева: первая страница окна, «✕»
@PreviewLightDark
@Composable
private fun SettingsPageDialogPreview() {
    PagePreview(title = stringResource(R.string.settings_title), isDialog = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            SettingsPageContent(PREVIEW_STATE.copy(recommendations = emptyList()), rememberScrollState(), 0.dp) {}
        }
    }
}
