# Экраны и компоненты UI

Перечень Activity, Fragment, диалогов, настроек, адаптеров, своих View и ресурсов разметки — того, что ещё на Views. Пакет везде — `me.zhanghai.android.files.<подпакет>`. Главный экран, «Свойства», настройки, хранилища, формы серверов, «О программе» — на Compose (страницы `ui/page/`): как устроены — [architecture.md](architecture.md), элементы — [compose.md](compose.md).

## Сводка

| Группа | Кол-во |
|---|---|
| Activity | 16 + база `AppActivity` |
| Fragment полноэкранные | 5 |
| PreferenceFragment | 2 + база |
| DialogFragment | 9 + 1 база |
| Свои Preference | 8 |
| Адаптеры | 2 + 4 базы в `ui/view/` (3 не используются) |
| Свои View и помощники в `ui/view/` | 18 файлов (5 не используются) |
| Разметка `res/` | layout 12, menu 2, xml 3 (из них настроек 1) |

## Activity

Все наследуют `app/AppActivity` (`AppCompatActivity`). Объявлены в `AndroidManifest.xml`; что принимают — [architecture.md](architecture.md), «Точки входа».

### Экраны (8)

Тема `Theme.MaterialFiles.Material3`, у просмотра картинок — `.Immersive`.

| Activity | Пакет | Внутри | Откуда открывается |
|---|---|---|---|
| `FileListActivity` | `filelist` | Compose: `FileListRoot` | лаунчер; «Открыть в новом окне»; выбор файла и папки внутри приложения |
| `SeparateFileListActivity` | `filelist` | как у `FileListActivity` (наследник) | папки, архивы и ссылки на серверы из других приложений; системный выбор файла; ярлыки папок и «Загрузки» |
| `TextEditorActivity` | `viewer.text` | `TextEditorFragment` | `VIEW` для `text/*`, JSON, XML и др. |
| `ImageViewerActivity` | `viewer.image` | `ImageViewerFragment` | `VIEW` для `image/*` |
| `SettingsActivity` | `settings` | прозрачная, Compose: стек со страницей `SettingsPage` | только `APPLICATION_PREFERENCES`; в приложении настройки — страница стека мест |
| `StandardDirectoryListActivity` | `settings` | `StandardDirectoryListFragment` | настройки |
| `BookmarkDirectoryListActivity` | `settings` | `BookmarkDirectoryListFragment` | настройки |
| `FtpServerActivity` | `ftpserver` | `FtpServerFragment` | панель мест; долгое нажатие на плитку в шторке |

### Хосты диалогов (5)

Прозрачная тема `.Translucent`: Activity только показывает один `DialogFragment` — чтобы диалог можно было открыть из уведомления, фонового сервиса или другой Activity.

| Activity | Пакет | Диалог |
|---|---|---|
| `FileJobConflictDialogActivity` | `filejob` | `FileJobConflictDialogFragment` |
| `FileJobErrorDialogActivity` | `filejob` | `FileJobErrorDialogFragment` |
| `ArchivePasswordDialogActivity` | `fileaction` | `ArchivePasswordDialogFragment` |
| `OpenFileAsDialogActivity` | `fileaction` | `OpenFileAsDialogFragment` |
| `EditBookmarkDirectoryDialogActivity` | `settings` | `EditBookmarkDirectoryDialogFragment` |

### Без UI (3)

Тема `.Translucent`: сделать действие и сразу `finish()`.

| Activity | Пакет | Что делает |
|---|---|---|
| `OpenFileActivity` | `fileaction` | открывает файл из ярлыка (`intent.action.OPEN_FILE`) |
| `EditFileActivity` | `fileaction` | передаёт файл внешнему редактору (`createEditIntent`) |
| `SaveAsActivity` | `viewer.saveas` | «Сохранить как» для `VIEW`/`SEND` от других приложений: выбор места через `FileListActivity.CreateFileContract` |

## Fragment

### Полноэкранные (5)

Наследуют `androidx.fragment.app.Fragment`, разметка через ViewBinding.

| Fragment | Пакет | Layout | Примечание |
|---|---|---|---|
| `TextEditorFragment` | `viewer.text` | `text_editor_fragment` | |
| `ImageViewerFragment` | `viewer.image` | `image_viewer_fragment` | ViewPager2 + `ImageViewerAdapter` |
| `StandardDirectoryListFragment` | `settings` | `standard_directory_list_fragment` | обёртка над `StandardDirectoryListPreferenceFragment` |
| `BookmarkDirectoryListFragment` | `settings` | `bookmark_directory_list_fragment` | перетаскивание (`advrecyclerview`) |
| `FtpServerFragment` | `ftpserver` | `ftp_server_fragment` | обёртка над `FtpServerPreferenceFragment` |

### Настройки — PreferenceFragment (2)

Наследуют `ui/view/PreferenceFragmentCompat` (над `preferencex` от takisoft).

| Fragment | Пакет | XML |
|---|---|---|
| `FtpServerPreferenceFragment` | `ftpserver` | `xml/ftp_server.xml` |
| `StandardDirectoryListPreferenceFragment` | `settings` | строится в коде |

## Диалоги — DialogFragment (9)

Наследуют `AppCompatDialogFragment`, внутри — `MaterialAlertDialogBuilder`.

### Файлы — `fileaction` (1)

| Диалог | Что делает | Layout |
|---|---|---|
| `OpenFileAsDialogFragment` | открыть как: текст, картинка и т. д.; через свою Activity | — |

### Фоновые операции (3)

Вызываются из `FileJobService` через Activity-хосты.

| Диалог | Пакет | Layout |
|---|---|---|
| `FileJobConflictDialogFragment` | `filejob` | `file_job_conflict_dialog_view` |
| `FileJobErrorDialogFragment` | `filejob` | `file_job_error_dialog_view` |
| `ArchivePasswordDialogFragment` | `fileaction` | `archive_password_dialog` |

### Закладки (1)

Вызывается через свою Activity-хост (из списка закладок и панели мест).

| Диалог | Пакет | Layout |
|---|---|---|
| `EditBookmarkDirectoryDialogFragment` | `settings` | `edit_bookmark_directory_dialog` |

### Просмотрщики (3)

| Диалог | Пакет | Вызывает |
|---|---|---|
| `ConfirmCloseDialogFragment` | `viewer.text` | `TextEditorFragment`: закрыть без сохранения |
| `ConfirmReloadDialogFragment` | `viewer.text` | `TextEditorFragment`: перечитать с потерей правок |
| `ConfirmDeleteDialogFragment` | `viewer.image` | `ImageViewerFragment`: удалить картинку |

### Настройки (1)

| Диалог | Пакет | Где |
|---|---|---|
| `MaterialListPreferenceDialogFragmentCompat` | `ui.view` | диалог выбора у `ListPreference` (из `PreferenceFragmentCompat`); `ListPreference` нет ни на одном экране — не используется |

### Абстрактные базы (2)

| Класс | Пакет | Наследники |
|---|---|---|
| `MaterialPreferenceDialogFragmentCompat` | `ui.view` | `MaterialListPreferenceDialogFragmentCompat` |
| `PreferenceFragmentCompat` | `ui.view` | 2 PreferenceFragment |

## Свои Preference (8)

Наследуют `androidx.preference.Preference` и его подклассы; все — на экране FTP-сервера (`xml/ftp_server.xml`).

| Пакет | Классы |
|---|---|
| `settings` (4) | `PathPreference` (база `FtpServerHomeDirectoryPreference`), `PasswordPreference`, `NonNegativeIntegerPreference`, `DefaultIfEmptyEditTextPreference` |
| `ftpserver` (4) | `FtpServerStatePreference`, `FtpServerUrlPreference`, `FtpServerHomeDirectoryPreference`, `FtpServerAddTilePreference` |

`simplemenu-preference` (rikka) в коде не используется — осталась только зависимость в `app/build.gradle`.

## Адаптеры

### Экранные (2)

| Адаптер | Пакет | База | Где |
|---|---|---|---|
| `BookmarkDirectoryListAdapter` | `settings` | `SimpleAdapter` + `DraggableItemAdapter` | список закладок |
| `ImageViewerAdapter` | `viewer.image` | `SimpleAdapter` | страницы просмотра картинок |

### Базы в `ui/view/` (4)

`SimpleAdapter` — база обоих адаптеров. Не используются: `ListAdapter` (с `ListDiffer`), `StaticAdapter`, `ViewPagerAdapter`.

## Свои View и помощники UI

Все — в `ui/view/`.

| Назначение | Используются | Не используются |
|---|---|---|
| Панели и прокрутка | `CoordinatorAppBarLayout` (на базе `FitsSystemWindowsAppBarLayout`), `CoordinatorScrollingFrameLayout` — разметка закладок, стандартных папок, FTP, текстового редактора; `ScrollingViewOnApplyWindowInsetsListener` — закладки | `CoordinatorScrollingLinearLayout` |
| Fast scroll | `ThemedFastScroller` — текстовый редактор | |
| Элементы списка | `DisabledAlphaImageView` (на базе `AspectRatioImageView`) — окно конфликта | `CheckableFrameLayout`, `CheckableForegroundLinearLayout`, `AutoGoneTextView` |
| Поля ввода и поиск | `ReadOnlyTextInputLayout`, `ReadOnlyTextInputEditText` — диалог закладки; `ScrollingChildEditText` — текстовый редактор; `AllowSoftInputHackAlertDialogCustomView` — пароль архива | `FixLayoutSearchView` |
| Картинки и страницы | `SaveStateSubsamplingScaleImageView`, `DepthPageTransformer` (`ViewPagerTransformers.kt`) — просмотр картинок | `ZoomOutPageTransformer` |

Библиотеки View, на которых держится UI: Material Components, `fastscroll` (zhanghai), `advrecyclerview` (перетаскивание в закладках), `subsampling-scale-image-view` и PhotoView (картинки), `systemuihelper`, `insetter`, `preferencex`. `licensesdialog` — только данные лицензий для `LicensesPage` (разбор `raw/licenses.xml`, тексты лицензий).

## Прочий UI вне экранов

| Что | Где |
|---|---|
| Уведомления фоновых операций | `filejob/FileJobNotificationTemplate.kt`, `util/NotificationTemplate.kt`, `util/ForegroundNotificationManager.kt` |
| Уведомление FTP-сервера | `ftpserver/FtpServerNotification.kt` |
| Плитка в шторке | `ftpserver/FtpServerTileService.kt` |
| Ярлыки приложения | `res/xml/shortcuts.xml` |

## Ресурсы разметки

| Папка | Кол-во | Что |
|---|---|---|
| `res/layout/` | 12 | экраны, диалоги и элементы списков на Views; `switch_preference_compat_widget_material3` — виджет переключателя для стиля Preference |
| `res/menu/` | 2 | `text_editor`, `image_viewer` |
| `res/xml/` | 3 | `ftp_server.xml` (настройки), `shortcuts.xml`, `netework_security_config.xml` |
