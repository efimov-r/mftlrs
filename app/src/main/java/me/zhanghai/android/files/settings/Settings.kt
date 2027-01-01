/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.settings

import android.os.Environment
import android.text.TextUtils
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.EnvironmentCompat2
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.StandardDirectorySettings
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.storage.AndroidAppDirectory
import me.zhanghai.android.files.storage.ExternalStorageVolumes
import me.zhanghai.android.files.storage.FileSystemRoot
import me.zhanghai.android.files.storage.PrimaryStorageVolume
import me.zhanghai.android.files.storage.Storage
import me.zhanghai.android.files.ui.theme.night.NightMode
import java.io.File

object Settings {
    // Встроенные записи — всегда в списке (удалить нельзя), добавленные пользователем — после них. По умолчанию в панели
    // мест — память и подключённые SD и USB (владелец, 2026-12-31): Root и Android/* без Shizuku или root не открыть. В
    // системном выборе файлов — только память (владелец, 2027-01-02)
    val STORAGES: SettingLiveData<List<Storage>> =
        ParcelValueSettingLiveData(
            R.string.pref_key_storages,
            listOf(
                FileSystemRoot(null, isVisible = false, isInSystemPicker = false),
                PrimaryStorageVolume(null, isVisible = true, isInSystemPicker = true),
                ExternalStorageVolumes(isVisible = true, isInSystemPicker = false),
                AndroidAppDirectory(
                    AndroidAppDirectory.Type.DATA, null, isVisible = false, isInSystemPicker = false
                ),
                AndroidAppDirectory(
                    AndroidAppDirectory.Type.OBB, null, isVisible = false, isInSystemPicker = false
                ),
            )
        )

    val FILE_LIST_DEFAULT_DIRECTORY: SettingLiveData<Path> =
        ParcelValueSettingLiveData(
            R.string.pref_key_file_list_default_directory,
            @Suppress("DEPRECATION")
            Paths.get(Environment.getExternalStorageDirectory().absolutePath)
        )

    val FILE_LIST_SHOW_HIDDEN_FILES: SettingLiveData<Boolean> =
        BooleanSettingLiveData(
            R.string.pref_key_file_list_show_hidden_files,
            R.bool.pref_default_value_file_list_show_hidden_files
        )

    val FILE_LIST_VIEW_TYPE: SettingLiveData<FileViewType> =
        EnumSettingLiveData(
            R.string.pref_key_file_list_view_type, R.string.pref_default_value_file_list_view_type,
            FileViewType::class.java
        )

    val FILE_LIST_SORT_OPTIONS: SettingLiveData<FileSortOptions> =
        ParcelValueSettingLiveData(
            R.string.pref_key_file_list_sort_options,
            FileSortOptions(FileSortOptions.By.NAME, FileSortOptions.Order.ASCENDING, true)
        )

    // Search results have their own view and "Directories first", for all directories.
    val FILE_LIST_SEARCH_VIEW_TYPE: SettingLiveData<FileViewType> =
        EnumSettingLiveData(
            R.string.pref_key_file_list_search_view_type,
            R.string.pref_default_value_file_list_search_view_type, FileViewType::class.java
        )

    val FILE_LIST_SEARCH_DIRECTORIES_FIRST: SettingLiveData<Boolean> =
        BooleanSettingLiveData(
            R.string.pref_key_file_list_search_directories_first,
            R.bool.pref_default_value_file_list_search_directories_first
        )

    // Сколько раз mftlrs сам спросил про уведомления: 1 — системное окно при первом запуске, 2 — объяснение при первой
    // фоновой операции; дальше не спрашивает (FileListPermissions). В экране настроек не показывается
    val NOTIFICATION_PERMISSION_REQUEST_COUNT: SettingLiveData<Int> =
        IntegerSettingLiveData(
            R.string.pref_key_notification_permission_request_count,
            R.integer.pref_default_value_notification_permission_request_count
        )

    // Termux принял RUN_COMMAND (allow-external-apps включён): время установки Termux (firstInstallTime) — после
    // отправки без отказа, 0 — до первой отправки и после отказа (terminal/Termux). Не совпадает с установленным Termux —
    // пункт «Рекомендаций»: заранее allow-external-apps не узнать, а переустановка его сбрасывает
    val TERMUX_EXTERNAL_APPS_ACCEPTED_INSTALL_TIME: SettingLiveData<Long> =
        LongSettingLiveData(
            R.string.pref_key_termux_external_apps_accepted_install_time,
            R.string.pref_default_value_termux_external_apps_accepted_install_time
        )

    // Экран энергосбережения Transsion открывали из «Рекомендаций»: модель телефона (Build.MODEL), "" — не открывали.
    // Модель, а не флаг: настройки переезжают на новый телефон, а там его надо открыть снова (BackgroundWork)
    val APP_SAVING_OPENED_MODEL: SettingLiveData<String> =
        StringSettingLiveData(
            R.string.pref_key_app_saving_opened_model, R.string.pref_default_value_empty
        )

    val CREATE_ARCHIVE_TYPE: SettingLiveData<Int> =
        ResourceIdSettingLiveData(R.string.pref_key_create_archive_type, R.id.zipRadio)

    val FTP_SERVER_ANONYMOUS_LOGIN: SettingLiveData<Boolean> =
        BooleanSettingLiveData(
            R.string.pref_key_ftp_server_anonymous_login,
            R.bool.pref_default_value_ftp_server_anonymous_login
        )

    val FTP_SERVER_USERNAME: SettingLiveData<String> =
        StringSettingLiveData(
            R.string.pref_key_ftp_server_username, R.string.pref_default_value_ftp_server_username
        )

    val FTP_SERVER_PASSWORD: SettingLiveData<String> =
        StringSettingLiveData(
            R.string.pref_key_ftp_server_password, R.string.pref_default_value_empty
        )

    val FTP_SERVER_PORT: SettingLiveData<Int> =
        IntegerSettingLiveData(
            R.string.pref_key_ftp_server_port, R.integer.pref_default_value_ftp_server_port
        )

    val FTP_SERVER_HOME_DIRECTORY: SettingLiveData<Path> =
        ParcelValueSettingLiveData(
            R.string.pref_key_ftp_server_home_directory,
            @Suppress("DEPRECATION")
            Paths.get(Environment.getExternalStorageDirectory().absolutePath)
        )

    val FTP_SERVER_WRITABLE: SettingLiveData<Boolean> =
        BooleanSettingLiveData(
            R.string.pref_key_ftp_server_writable, R.bool.pref_default_value_ftp_server_writable
        )

    val NIGHT_MODE: SettingLiveData<NightMode> =
        EnumSettingLiveData(
            R.string.pref_key_night_mode, R.string.pref_default_value_night_mode,
            NightMode::class.java
        )

    val FILE_NAME_ELLIPSIZE: SettingLiveData<TextUtils.TruncateAt> =
        EnumSettingLiveData(
            R.string.pref_key_file_name_ellipsize, R.string.pref_default_value_file_name_ellipsize,
            TextUtils.TruncateAt::class.java
        )

    // Back in the root of the main screen, separately for narrow and wide windows: phone and DeX share settings.
    val ROOT_BACK_ACTION_NARROW: SettingLiveData<RootBackAction> =
        EnumSettingLiveData(
            R.string.pref_key_root_back_action_narrow, R.string.pref_default_value_root_back_action,
            RootBackAction::class.java
        )

    val ROOT_BACK_ACTION_WIDE: SettingLiveData<RootBackAction> =
        EnumSettingLiveData(
            R.string.pref_key_root_back_action_wide, R.string.pref_default_value_root_back_action,
            RootBackAction::class.java
        )

    val STANDARD_DIRECTORY_SETTINGS: SettingLiveData<List<StandardDirectorySettings>> =
        ParcelValueSettingLiveData(R.string.pref_key_standard_directory_settings, emptyList())

    val BOOKMARK_DIRECTORIES: SettingLiveData<List<BookmarkDirectory>> =
        ParcelValueSettingLiveData(
            R.string.pref_key_bookmark_directories, listOf(
                BookmarkDirectory(
                    application.getString(R.string.settings_bookmark_directory_screenshots),
                    Paths.get(
                        File(
                            @Suppress("DEPRECATION")
                            Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_PICTURES
                            ), EnvironmentCompat2.DIRECTORY_SCREENSHOTS
                        ).absolutePath
                    )
                )
            )
        )

    // Android/data, Android/obb и всё вне хранилищ: каким путём открывать (ClosedFolders)
    val CLOSED_FOLDER_ACCESS: SettingLiveData<ClosedFolderAccess> =
        EnumSettingLiveData(
            R.string.pref_key_closed_folder_access, R.string.pref_default_value_closed_folder_access,
            ClosedFolderAccess::class.java
        )

    val ARCHIVE_FILE_NAME_ENCODING: SettingLiveData<String> =
        StringSettingLiveData(
            R.string.pref_key_archive_file_name_encoding,
            R.string.pref_default_value_archive_file_name_encoding
        )

    val OPEN_APK_DEFAULT_ACTION: SettingLiveData<OpenApkDefaultAction> =
        EnumSettingLiveData(
            R.string.pref_key_open_apk_default_action,
            R.string.pref_default_value_open_apk_default_action,
            OpenApkDefaultAction::class.java
        )

    val PICK_START_DIRECTORY: SettingLiveData<PickStartDirectory> =
        EnumSettingLiveData(
            R.string.pref_key_pick_start_directory, R.string.pref_default_value_pick_start_directory,
            PickStartDirectory::class.java
        )

    // Листание папок свайпом по крошкам: со сдвигом экрана и кэшем списков крошек. Выключено — всё как без него
    val FILE_LIST_FOLDER_SWIPE: SettingLiveData<Boolean> =
        BooleanSettingLiveData(
            R.string.pref_key_file_list_folder_swipe,
            R.bool.pref_default_value_file_list_folder_swipe
        )

    val READ_REMOTE_FILES_FOR_THUMBNAIL: SettingLiveData<Boolean> =
        BooleanSettingLiveData(
            R.string.pref_key_read_remote_files_for_thumbnail,
            R.bool.pref_default_value_read_remote_files_for_thumbnail
        )
}
