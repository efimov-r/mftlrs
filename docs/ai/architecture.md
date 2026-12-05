# Архитектура

Как устроен код: где что лежит и как работает. Основа — upstream 1.7.5, с 2026-11-21 код развивается независимо; недоделанное помечено `TODO(mftlrs)`. Пути — от `app/src/main/java/me/zhanghai/android/files/`, если не указано иное. Строки кода и библиотеки по функциям — [features.md](features.md).

## Обзор

```
Activity / Fragment (filelist, viewer, storage, settings…)
        │ LiveData, ViewModel
        ▼
java8.nio.file.Files / Path  ← единый API для всех источников
        │
FileSystemProviders ──► linux ─► Linux syscalls (JNI)          ┐
                    ├─► root  ─► AIDL ─► процесс root/Shizuku  │ локальные
                    ├─► archive ─► libarchive (JNI)            ┘
                    ├─► document, content ─► SAF (ContentResolver)
                    └─► ftp/ftps/ftpes, sftp, smb, dav/davs ─► сетевые клиенты
        ▲
FileJobService (копирование, удаление, архивы…) и FtpServerService работают через тот же API
```

Главная идея upstream: UI не знает, откуда файл. Любой источник — это `Path` своего `FileSystemProvider`; копирование между источниками, свойства, миниатюры и FTP-сервер работают с любым `Path` без правок UI.

## Запуск приложения

- **Класса `Application` нет.** Инициализация — в `app/AppProvider.kt`: ContentProvider создаётся раньше любой Activity, сохраняет глобальный `application` и вызывает по порядку `appInitializers` из `app/AppInitializers.kt`:
  1. `disableHiddenApiChecks` — JNI `hiddenapi.c`;
  2. отладка WebView в debug;
  3. Coil (`coil/CoilInitializer.kt`);
  4. установка провайдеров ФС (`provider/FileSystemProviders.kt`), фоновая инициализация jcifs (NetBIOS, SMB1), назначение authenticator'ов сетевым клиентам;
  5. миграции настроек по `versionCode` (`app/AppUpgrader.kt`; сейчас миграций нет);
  6. принудительная инициализация LiveData на главном потоке;
  7. цвет темы и ночной режим;
  8. каналы уведомлений.
- Системные сервисы — глобальные `val` в `app/SystemServices.kt` (`packageManager`, `notificationManager`, `defaultSharedPreferences`, общий `okHttpClient`…). DI-фреймворка нет.
- Все Activity наследуют `app/AppActivity.kt`: применяет цвет темы и ночной режим до `onCreate`.

## Точки входа (AndroidManifest)

| Компонент | Зачем |
|---|---|
| `filelist.FileListActivity` | лаунчер; `VIEW` папок и архивов (список MIME в манифесте); системный выбор файла: `GET_CONTENT`, `OPEN_DOCUMENT`, `CREATE_DOCUMENT`; свои действия `VIEW_DOWNLOADS` (ярлык) |
| `fileaction.OpenFileActivity` | действие `…intent.action.OPEN_FILE` — открыть файл по пути (из ярлыков на рабочем столе; в ярлыке — полное имя класса, после переноса класса старые ярлыки не открываются) |
| `fileaction.EditFileActivity`, `OpenFileAsDialogActivity` | пункты «Изменить» и «Открыть как» в системном chooser |
| `viewer.text.TextEditorActivity` | `VIEW` для `text/*`, JSON, XML, YAML, скриптов |
| `viewer.image.ImageViewerActivity` | `VIEW` для `image/*` |
| `viewer.saveas.SaveAsActivity` | `VIEW` с `content://` и `SEND` — сохранить присланный файл |
| `storage.*Activity` | добавление и правка хранилищ и серверов (прозрачные диалоги и полноэкранные формы) |
| `ftpserver.FtpServerActivity` | экран FTP-сервера; `…MANAGE_FTP_SERVER`; настройки плитки |
| `settings.SettingsActivity` | `APPLICATION_PREFERENCES` — прозрачная, внутри стек со страницей `SettingsPage` |
| `filejob.FileJobService` | foreground service `specialUse`: все операции с файлами |
| `ftpserver.FtpServerService`, `FtpServerTileService` | FTP-сервер и плитка в шторке |
| `app.AppProvider` | инициализация (см. выше) |
| `file.FileProvider` | `content://` для отдачи файлов другим приложениям (`<applicationId>.file_provider`) |
| `rikka.shizuku.ShizukuProvider` | связь с Shizuku |

Разрешения: `MANAGE_EXTERNAL_STORAGE` (доступ ко всем файлам; `minSdk` 30 — единственный путь к файлам, `WRITE_EXTERNAL_STORAGE` убрано), `POST_NOTIFICATIONS`, `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`, `INTERNET`, `WAKE_LOCK`, `FOREGROUND_SERVICE_SPECIAL_USE`, `INSTALL_SHORTCUT`. `allowBackup="true"`, `usesCleartextTraffic="true"` (FTP, HTTP-WebDAV), `requestRawExternalStorageAccess`.

## Файловый бэкенд — `provider/`

- **API:** NIO2 из бэкпорта `retrofile`: импорты `java8.nio.file.*` и `java8.nio.channels.*`, не `java.nio.*`.
- **Регистрация:** `FileSystemProviders.install()` — провайдер по умолчанию `LinuxFileSystemProvider` (схема `file`), плюс `archive`; если процесс не root — ещё `content`, `document`, `ftp`, `ftps`, `ftpes`, `sftp`, `smb`, `dav`, `davs`. Тип файла по умолчанию определяет `common/AndroidFileTypeDetector`.
- **`common/`** — общая база всех провайдеров:
  - `ByteString`, `ByteStringListPath` — путь хранится байтами, а не `String`: имена в битой кодировке не ломают операции;
  - POSIX-атрибуты: `PosixFileAttributes`, `PosixFileAttributeView`, `PosixFileMode`, `PosixUser`, `PosixGroup`;
  - копирование: `CopyOptions`, `ProgressCopyOption` (прогресс для уведомлений), `ForeignCopyMove` — копирование между разными провайдерами потоками;
  - слежение за изменениями: `PathObservable`, `LocalWatchService` (inotify), `PollingWatchService` (опрос для сети);
  - поиск: `Searchable`, `WalkFileTreeSearchable`;
  - `UserActionRequiredException` — операции нужен ответ пользователя (пароль архива, доступ SAF).
- **Типовой пакет провайдера** (`ftp`, `sftp`, `smb`, `webdav`, `archive`, `document`): `XxxFileSystemProvider` (object), `XxxFileSystem`, `XxxPath`, `XxxFileAttributes` / `…AttributeView`, `XxxCopyMove`, расширения `OpenOptionsXxx…`, `PathXxx…`. У сетевых — `client/`: `Authority` (хост, порт, логин), `Authenticator` (берёт пароль из сохранённого хранилища), `Client` (соединения и операции), `FileByteChannel` (`SeekableByteChannel` поверх сети).
- **`linux/`** — локальная ФС без `java.io.File` и разбора `ls`: `syscall/Syscall.kt` → JNI `app/src/main/jni/syscall.c` (`stat`, `open`, `readdir`, `inotify`, `getmntent`, xattr/SELinux через libselinux…). `LocalLinuxWatchService` — inotify; `media/MediaScanner.kt` — сообщает MediaStore об изменениях.
- **`root/` + `remote/` + `aidl/`** — доступ с правами root или shell:
  - `LinuxFileSystemProvider` — `RootableFileSystemProvider`: каждый вызов идёт через `callRootable` (`root/RootablePath.kt`), по настройке `ROOT_STRATEGY`: `NEVER`, `AUTOMATIC` (root, только если путь этого требует), `ALWAYS`;
  - root-провайдер передаёт вызов по AIDL (`IRemoteFileSystemProvider` и др.) в отдельный процесс; запускает его `ShizukuFileServiceLauncher`, если Shizuku доступен, иначе `LibSuFileServiceLauncher` (`su` через libsu). Таймаут — 15 с;
  - в том процессе `RootFileService.main()` ставит только `linux` и `archive` (`isRunningAsRoot`) и грузит код приложения через `createPackageContext(BuildConfig.APPLICATION_ID)`;
  - `remote/` — Parcelable-обёртки для передачи потоков, атрибутов, исключений через Binder.
- **`archive/`** — архивы через libarchive (JNI): чтение `archiver/ArchiveReader`, `ReadArchive`; запись `ArchiveWriter`, `WriteArchive` (используется `ArchiveFileJob`). Путь внутри архива — `createArchiveRootPath()`; пароль — `ArchivePasswordRequiredException` → `fileaction/ArchivePasswordDialogActivity`. Кодировка имён — настройка `ARCHIVE_FILE_NAME_ENCODING`.
- **`document/`** — деревья Storage Access Framework (SD-карты, USB, сторонние DocumentsProvider) по URI из `OPEN_DOCUMENT_TREE`; `resolver/ExternalStorageProviderHacks.kt` — обходы для системного провайдера. **`content/`** — отдельные `content://`-файлы из других приложений.
- **Сетевые клиенты:**
  - FTP, FTPS, FTPES — commons-net (`ftp/client/Protocol.kt`), активный и пассивный режим (`Mode.kt`);
  - SFTP — sshj + BouncyCastle (`sftp/client/SecurityProviderHelper.kt` подменяет урезанный BC Android'а); `net/schmizz/sshj/sftp/RemoteFileAccessor.java` — доступ к внутренностям sshj;
  - SMB — smbj 0.11.5; список общих папок — dcerpc (`ServerService`); имена NetBIOS — jcifs-ng; `SmbWatchService` — уведомления об изменениях; `com/hierynomus/smbj/share/*Accessor.java` — доступ к внутренностям smbj;
  - WebDAV — dav4jvm + OkHttp, cookies — `webdav/client/MemoryCookieJar.kt`; `at/bitfire/dav4jvm/DavResourceAccessor.java`.

## Хранилища — `storage/`

- `Storage.kt` — абстрактный Parcelable: `id`, `customName`, `path`, `linuxPath`, `iconRes`, `isVisible` (показывать в панели мест — у всех типов, 2026-12-05), `isRemovable` (встроенные — только скрыть), `createIntent`, `withSettings(customName, isVisible)`. Наследники: встроенные — `DeviceStorage` (`FileSystemRoot` — `/`, `PrimaryStorageVolume` — внутренняя память), `ExternalStorageVolumes` (SD и USB одной записью «Внешнее хранилище»: подключённые тома — `mountedExternalStorageVolumes` по `StorageVolumeListLiveData`, в панели мест каждый отдельно; SD от USB публичным API не отличить), `AndroidAppDirectory` (Android/data и obb, по умолчанию скрыты; `getAccess()` — напрямую, через Shizuku, через `su` — тот же выбор, что у `RootFileService`, — иначе системные «Файлы» или никак); добавленные — `DocumentTree` (SAF), `FtpServer`, `SftpServer`, `SmbServer`, `WebDavServer` — серверы вместе с паролями.
- Список хранится в `Settings.STORAGES` (по умолчанию все встроенные); правки — `Storages.kt` (add, replace, move, remove).
- Экраны — страницы на Compose в стеке настроек и мест (2026-12-05): список «Хранилища» `StorageListPage` (порядок — `MftlrsReorder.kt`), хранилище `StoragePage` (имя, путь, видимость, удаление с подтверждением на месте), «Добавить хранилище» `AddStoragePage` (папка — `OpenDocumentTree` прямо со страницы). Формы серверов — тоже страницы (2026-12-05): `<Протокол>ServerPage(storageId)` — `null` добавление (поверх `AddStoragePage`, добавлен — `backPast(AddStoragePage)`), иначе «Параметры подключения» со страницы хранилища (какую форму открыть — `connectionSettingsPage` в `StoragePage.kt`); общее — `ServerForm.kt` (`ServerFormContent` — соединение и кнопки, поля с пояснениями, имя за адресом, порт за протоколом, ошибки полей, проверка хоста и порта), логика без Android — `ServerAddress.kt` (ссылка в поле адреса → части, путь, имя по умолчанию; тесты), «Соединиться и добавить» — `ServerConnectionViewModel` (сервер на время проверки — во временных у `*ServerAuthenticator`; «Отменить»; не вышло — `ServerConnectionProblem` по цепочке причин и подсказки о сети по `PhoneNetwork`), ключ SFTP из файла — `SftpPrivateKeyViewModel`, кодировка FTP — `FtpEncodingPage` (общий список `settings/EncodingList.kt`, выбор — `backWithResult`). SMB — сначала `LanSmbServerListPage` (поиск в сети), с неё — `SmbServerPage(host = …)`.
- Панель мест (`navigation/NavigationItems.kt`): видимые хранилища по порядку списка; «Внешнее хранилище» — подключённые тома, Android/data и obb — куда вести, решает `getAccess()` при тапе; карандаш у хранилища и «Добавить хранилище…» открывают те же страницы (`NavigationItem.Listener.openPage`).
- `*ServerAuthenticator.kt` — отдают сетевым клиентам пароль по `Authority` из сохранённых хранилищ.
- Поиск SMB в сети — `LanSmbServerSearch.search(addresses)` (Flow): служба Computer Browser и опрос NetBIOS по адресам, блокирующие вызовы jCIFS — до 60 сразу на `Dispatchers.IO.limitedParallelism`; держит поиск `LanSmbServerSearchViewModel` страницы (уходит страница — поиск отменяется): сначала сеть телефона, потом поиск по её подсети.
- Сеть телефона — `PhoneNetwork.read()` (не в главном потоке, не бросает): сеть трафика mftlrs (`activeNetwork`, VPN по приложениям учтён), под VPN — Wi-Fi или кабель среди `allNetworks`; адрес и длина префикса — `LinkProperties`; забирает ли VPN локальные адреса — по маршруту: UDP-сокет `connect` к адресу подсети (пакетов не шлёт) и чей адрес ядро выбрало источником (`isRoutedThroughVpn` — то же для адреса сервера); строгий частный DNS — `privateDnsServerName`; точка доступа на телефоне — по имени интерфейса (`ap0`, `swlan0`, `softap0`, `wlan1`…), без гарантии; иначе — любой частный адрес (`getLocalAddress`). Подсеть и адреса поиска — `Ipv4Subnet` (вся подсеть до /24, больше — /24 вокруг телефона; тесты). Имени Wi-Fi нет: нужно разрешение на местоположение.
- Тома системы (SD, USB) — `StorageVolumeListLiveData` по `StorageManager`: показываются только тома, о которых сообщила система.

## Главный экран — `filelist/`

Три уровня:

- `filelist/` — `FileListActivity`, `FileListViewModel` (с `FileListUiState`, `FileListEvent`), `FileListUiLogic.kt` (чистые расчёты), `FileListIntents.kt`, `FileListPermissions.kt`;
- `filelist/ui/` — всё на Compose: `FileListRoot`, `FileListScreen`, `FileListContent`, `FileListItems`, `FileListTopBar`, `FileListBreadcrumbs`, `FileListBottomBar`, `FileListFab`, `FileListNavigation`, `ExitConfirmation`, `FileItemListener`; окна экрана — страницы в `filelist/ui/page/` (`*Page.kt`, ниже «Окна и страницы»);
- `filelist/data/` — данные экрана: чтение папки и поиск (`DirectoryFiles.kt`, `SearchFiles.kt` — Flow), `TrailData`/`TrailLiveData` (цепочка пути с прокруткой каждой папки и стек прыжков: «Назад» в папке прыжка возвращает туда, откуда прыгнули, с поиском `JumpSearch` — [decisions.md](decisions.md), «„Назад“ после прыжка»), `BreadcrumbData`/`BreadcrumbLiveData`, `FileItemSet`, `PasteState`, `PickOptions`, `SearchState`, `CreateArchiveType`, LiveData вида и сортировки.

Снаружи `filelist/` используют только `FileListActivity` — как экран выбора папки или файла (`settings/`, `storage/`, `viewer/saveas/`). Общее, что раньше лежало в `filelist/`: расширения `Path` и `FileItem` (`name`, `toUserFriendlyString`, `isRemotePath`…), слежение за путём (`Path.observeChanges`, `PathChanges.kt`; был `PathObserver`) — в `file/`; `FileSortOptions`, `FileViewType`, `OpenApkDefaultAction` — в `settings/`; `OpenFileActivity`, `EditFileActivity`, «Открыть как» — в `fileaction/`.

- `FileListActivity` — без фрагментов, View и разметки, MVVM; плюс контракты выбора файла и папки внутри приложения (`OpenFileContract`, `CreateFileContract`, `OpenDirectoryContract`):
  - `setContent { FileListRoot(...) }` (`filelist/ui/FileListRoot.kt`): `FileListNavigation` (в широком окне — постоянная панель мест слева), внутри неё `FileListScreen` — раскладка из слотов; отступы под системные панели — `windowInsets` из слушателя insets на `android.R.id.content` (там же флаги `layoutInStatusBar`, `layoutInNavigation`), клавиатура — отдельно `imeInset` (`adjustResize`, анимация по кадрам — [gotchas.md](gotchas.md), «Клавиатура на главном экране»);
  - `FileListRoot` собирает `FileListViewModel.uiState` через `collectAsStateWithLifecycle`, каждая часть (`Content`, `TopBar`, `SelectionBar`, `BottomBar`) — в свой composable; действия Compose вызывают методы ViewModel напрямую, `FileItemListener` списка реализует ViewModel;
  - «Назад» — 4 `BackHandler` в `FileListRoot` в порядке очереди (срабатывает первым последний): подтверждение выхода (`FileListExitConfirmation`: по настройке ширины окна спрашивает, сворачивает или закрывает; в широком окне вопрос — диалог в своём окне; выключено при выборе файла для другого приложения), вверх по крошкам, поиск, режим выбора нескольких файлов. Меню панели (`DropdownMenu`) — свои окна, «Назад» закрывает их само; нижние панели (`PageSheet`: места и окна-страницы в узком окне) — в окне экрана со своим `BackHandler`, который появляется вместе с панелью и потому срабатывает первым;
  - окна экрана — стеки страниц во `FileListViewModel`: `windowStack` — все разовые модальные окна («+», «Создать ссылки здесь», «Копировать путь», «Битая ссылка», «Закрыть mftlrs?», переименование, «Перейти к…», архив, удаление, замена, APK, ярлык, «Свойства»; открываются `reset(страница)`, «Закрыть mftlrs?» открывает `FileListExitConfirmation`), `viewSortStack` — окно у кнопки, `navigationStack` — места. Их показывают `MftlrsPageContainer` в `FileListRoot`, стек мест — `MftlrsRootPageContainer` и `MftlrsPageRoot` (ниже, «Панель мест»); страницы берут `FileListViewModel` из `LocalFileListViewModel`, действия пунктов мест — `LocalNavigationItemListener`, оба ставит `FileListRoot`;
  - создать файл или папку — «+» верхней панели: `FileListViewModel.openCreate` открывает стек «+» с `CreatePage` (при выборе папки и сохранении для другого приложения — сразу `CreateNamePage`), результат — `FileListViewModel.onCreateOk`; при выборе для другого приложения — `CreateButton`: только «Новая папка» или ничего; FAB (`FileListFab`) открывает нижнюю панель мест;
  - режим выбора нескольких файлов — флаг `FileListViewModel.isSelectionMode`, отдельно от выделения (`FileItemSet`): включается и выключается кнопкой-переключателем на панели (`FileListTopBarAction.SELECT`), включается любым выделением (`selectFiles(…, true)`) или Ctrl+A и держится без отметок; выключает `stopSelectionMode` («Назад», кнопка, смена списка) или действие, снявшее последние отметки (`deselectAfterAction`). Выделение живёт в одном списке — смена списка его снимает (`endSelectionForNewList`): смена текущей папки любым способом (`onCurrentPathChanged` сравнивает с `lastPath`), тап по месту в панели мест (даже по текущей папке), открытие и закрытие поиска (`expandSearch`, `collapseSearch`), новый запрос (`search`). В результатах поиска можно отметить файлы из разных папок; перед операцией пути внутри другой отмеченной папки выкидываются (`makePathListForJob` → `pathsWithoutNested`). Флаг — в `FileListUiState.Content.isSelectionMode` (флажки у элементов), `TopBar.isSelectionMode` (включённая кнопка) и `SelectionBar.isVisible`; действия над отмеченными — в островке `FileListSelectionIsland` внизу, виден весь режим, и без отметок (тогда — «Выбрать все», при выборе для другого приложения ещё неактивная «Выбрать»). «Выбрать все» в островке — переключатель: `toggleSelectAll` запоминает отметки (`selectAllSnapshot`) и возвращает их, пока отмечено всё (`SelectionBar.isAllSelected` пересчитывается и при смене файлов на экране). Вход в режим через Ctrl+A ставит `isSelectionStartedBySelectAll`: кнопки «Выбрать все» в островке нет до конца режима. Ctrl+A в режиме отмечает всё, если отмечено не всё. При выборе нескольких файлов для другого приложения режим постоянный (`isSelectionPersistent`): включается в `start()`, смена списка снимает только снимок «Выбрать все» (`endSelectionForNewList`), `BackHandler` режима выключен (`SelectionBar.isPersistent`), кнопки-переключателя нет, тап по месту в панели мест отметки не снимает; FAB видна и поднята над островком (`FileListRoot`), отступ списка снизу — под FAB и островок (`FileListContent`). Тап по элементу в режиме отмечает только выбираемое (`isFileSelectable`), остальное открывается — папка ведёт в себя; флажок у невыбираемого прозрачный (список) или скрыт (сетка);
  - элемент списка (`FileListItems.kt`): тап — открыть, в режиме выбора — отметить; меню: «Выбрать» (кроме отмеченного) и действия с этим файлом, в том числе на отмеченном (`FileItemMenuContent`). Долгое нажатие — элемент поднимается над затемнённым экраном, меню у него: слой `ui/compose/MftlrsContextMenu.kt` вокруг `FileListNavigation` в `FileListRoot`, под окнами-страницами; пока поднят, элемент рисует себя в снимок слоя, а не на экран. Правая кнопка мыши (`contextMenuPointer`) — `DropdownMenu` у места нажатия, без подъёма. Пункты запоминаются при открытии (`shownMenuItems`, у поднятого — в лямбде меню): иначе после «Выбрать» закрывающееся меню меняло бы размер и съезжало;
  - в Activity — только состояния элементов Compose: `LazyGridState` списка (позицию прокрутки отдаёт ViewModel через `snapshotFlow` → `scrollPosition`, она уходит в `TrailData` при переходе), `TextFieldState` поля имени файла и флаг его фокуса; при повороте и выгрузке процесса — `onSaveInstanceState` (с ними — флаг боковой панели);
  - в `repeatOnLifecycle(STARTED)` Activity собирает события `FileListEvent` и выполняет их: тосты, интенты из `FileListIntents.kt` (открыть файл, поделиться, установить APK, новое окно, результат выбора), буфер обмена, Termux (`terminal/Termux.kt`; пункт меню — только при `Termux.isReady`, разрешение `RUN_COMMAND` запрашивают «Рекомендации» настроек, ответ Termux принимает `Termux.ResultReceiver`), ярлык;
  - `NavigationItem.Listener` — Activity передаёт действия боковой панели во ViewModel;
  - разрешения — `FileListPermissions.kt`: лаунчеры `registerForActivityResult`. Доступ ко всем файлам — при каждом возврате на экран (`onResume`), пока его нет: объяснение `PermissionRationalePage` в своём стеке `FileListViewModel.permissionStack` (поверх других окон; ответ — событие `FileListEvent.PermissionRationaleResult`, «Назад» — отказ: ViewModel следит, что стек опустел без ответа); в папке тома хранилища без доступа вместо списка — «Нет доступа к файлам» (`Content.isStorageAccessMissing`) с кнопкой «Разрешить» (`FileListEvent.RequestAllFilesAccess`), после выдачи список перечитывается. Уведомления (13+) — два раза и хватит, счётчик `Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT`: системное окно при первом запуске, объяснение при первой фоновой операции (`FileListEvent.FileJobStarted` из `pasteFiles`, `deleteFiles`, `onCreateArchiveOk`); дальше — пункт «Уведомления выключены» в настройках (`SettingsPreferenceFragment`, `createAppNotificationSettings`); сочетания клавиш — `onKeyShortcut` → `FileListViewModel.onKeyShortcut`.
- `FileListViewModel` — состояние экрана `uiState` (`StateFlow<FileListUiState>`; LiveData ниже наблюдаются через `asFlow`, пока есть подписчик, `WhileSubscribed(5 с)` — иначе папка перечитывалась бы в фоне; файлы фильтрует и сортирует `updateFiles`, пункты панелей — `updateSelectionBar`, `updateBottomBar`; сами расчёты — чистые функции в `FileListUiLogic.kt`: подзаголовок, статусы списка, фильтр и сортировка, пункты панели выделения и нижней панели, изменение выделения и `PasteState` — их проверяют unit-тесты, [testing.md](testing.md)) и действия экрана: `start(intent)` — путь и режим выбора из интента, поиск с задержкой 1 с (`delay` в `viewModelScope`), `onTopBarAction`, `onSelectionAction`, `onBottomBarAction`, `openFile` (режим выбора, APK по настройке, папка или архив, иначе интент), результаты диалогов, сочетания клавиш. Задачи `FileJobService` (копирование, удаление, архив и др.) запускает сама через `application`-контекст. Источники: история (`TrailLiveData`), текущий путь, список папки или поиска (`_fileList`, ниже), выделение (`FileItemSet`), буфер вырезать/копировать (`PasteState`), режим выбора (`PickOptions`), вид и сортировка — общие или для конкретной папки (`FileViewSortPathSpecificLiveData`, `settings/PathSettings.kt`).
- Список — `FileListViewModel._fileList` (`StateFlow<Stateful<List<FileItem>>>`, 2026-12-03): путь и поиск (`combine` их `asFlow`) → `flatMapLatest` — новая папка или запрос прерывают недочитанное. Папка — `Path.directoryFiles` (`filelist/data/DirectoryFiles.kt`): читается сразу, по «Обновить» (`fileListReloads`) и по изменению (`Path.observeChanges`, `file/PathChanges.kt`); изменения, пока экран не собирает список (`isFileListShown` — `subscriptionCount` у `_fileList`, то есть `uiState` с `WhileSubscribed(5 с)`), только отмечаются флагом и перечитываются при возврате — как `FileListLiveData` upstream. Поиск — `Path.searchFiles` (`SearchFiles.kt`): найденное частями каждые 500 мс, без слежения. Блокирующие вызовы — в `runInterruptible(Dispatchers.IO)` ([gotchas.md](gotchas.md), «Отмена файловых вызовов…»).
- Режим выбора (`PickOptions.Mode`: `OPEN_FILE`, `CREATE_FILE`, `OPEN_DIRECTORY`) — приложение работает как системный выбор файла для других приложений. `OPEN_ANY` — свой: цель новой ссылки из панели «+» (`FileListActivity.PickLinkTargetContract`, действие `ACTION_PICK_LINK_TARGET`), файл или папка только в хранилище `PickOptions.sameStorageAs`.

## Окна и страницы — `ui/page/`

Все окна поверх экрана — страницы в стеке; стек показан в контейнере по ширине окна. Решение — [decisions.md](decisions.md), «Окна и страницы: одна система»; план переноса остальных окон — [todo.md](todo.md); элементы — [compose.md](compose.md).

- `MftlrsPage` — страница: `Parcelable` data class или object, параметры — поля (id и пути), `title()`, `height(isWide)` (`CONTENT`, `BOUNDED` или `FULL`; может зависеть от ширины окна), `dialogWidth` (ширина окна в широком окне, по умолчанию 560 dp), `scrimAlpha`, `hasCancel`, `MftlrsPageScope.Content()`. От контейнера — `MftlrsPageScope`: `isWide`, `open`, `back`, `backPast(page)` (назад вместе с этой страницей: форма сервера после добавления уходит с «Добавить хранилище»), `backWithResult(result)` и `PageResultEffect` (страница поверх отдаёт выбор той, что её открыла: кодировка FTP), `close`.
- `MftlrsPageStack` — стек без Compose (`StateFlow` записей «id + страница»), лежит там, где окно открывают (`FileListViewModel`); id записи растёт — по нему контейнер понимает направление; результаты страниц — `results` (id записи → значение), снимаются вместе с записью. Unit-тест — `MftlrsPageStackTest`.
- `MftlrsPageContainer` — окно стека: уже 600 dp — `PageSheet` (панель снизу, слой в окне экрана), шире — `PageDialog` (окно `Dialog` во весь экран, своё затемнение и анимация, системные выключены) или, если у стека есть якорь (`MftlrsPageAnchor` на кнопке), `PagePopover` — слой в окне экрана под кнопкой, без затемнения («Вид и сортировка»). Внутри — `PageLayout`: шапка `PageHeader` над страницами, сдвиг, затухание, высота и ширина окна по одной доле перехода `PageTransition` (300 мс; ширина — у диалога и окна у кнопки: каждая страница меряется по своей `dialogWidth`, не больше места, окно — между ними, страница по центру; у панели снизу — вся ширина); `CONTENT` — в `verticalScroll` контейнера над панелью навигации и клавиатурой; `FULL` — над клавиатурой, а под панель навигации (панель снизу, постоянная панель) прокручивается сама по `MftlrsPageScope.contentPadding`. Один «Назад» на контейнер; смена страницы и закрытие снимают фокус.
- Стек с постоянным корнем (места): `MftlrsRootPageContainer` — в широком окне показывает только страницы глубже корня (диалог, закрыть — `backToRoot`), в узком — весь стек в панели снизу, если её открыли (`isRootOpen`) или в стеке есть страницы глубже (тогда сам ставит `onRootOpenChange(true)`, чтобы «←» вёл к корню). Корень в широком окне рисует `MftlrsPageRoot` в постоянной панели: без шапки, «Назад» и закрытия, `isWide = true`; появляется кадром позже, чтобы запись не была в двух местах сразу. Хранилища записей и учёт записей на экране (`PageEntryStores`) у окна и постоянной панели общие, `SaveableStateHolder` — свой.
- Состояние записи — `PageEntryState`: `SaveableStateHolder` (ключ «id стека:id записи») и своё хранилище ViewModel; снимается, когда записи нет ни в стеке, ни на экране. Поля, которые должны пережить смену ширины, — `rememberMftlrsPageTextFieldState` / `rememberMftlrsPageState` / `rememberMftlrsPageObject` (в хранилище ViewModel записи), не `rememberSaveable` — [gotchas.md](gotchas.md), «`rememberSaveable` в странице теряется при смене ширины».
- Ширина изменилась без пересоздания Activity (DeX, split screen) — контейнер пропускает кадр без страниц и показывает их в новом виде.
- Стеки переживают пересоздание Activity (ViewModel), выгрузку процесса — нет: окна закрыты.
- Превью: страница в два слоя — `Content()` берёт экран, состояние записи, пути и действия, `private fun XxxPageContent(...)` только рисует по простым значениям (строки, флаги, лямбды). Превью в конце файла страницы (`@PreviewLightDark`) рисуют `XxxPageContent` в `PagePreview` (`ui/page/PagePreview.kt`) — окно без стека: фон, ручка или отступ диалога, `PageHeader`, отступ снизу как у контейнера.

## Панель мест — `navigation/`

- Состав — `NavigationItems.kt`, `navigationItems`: видимые хранилища → тома SD и USB → «Добавить хранилище» → стандартные папки (Alarms, DCIM, Documents, Download, Movies, Music, Notifications, Pictures, Podcasts, Ringtones) → закладки → меню (FTP-сервер, Настройки, О программе).
- Список — корень стека мест `FileListViewModel.navigationStack`: страница `NavigationPage` (`filelist/ui/page/NavigationPage.kt`, `FULL`) из `NavigationItemListLiveData`, прокрутка — `rememberMftlrsPageObject`; действия идут в `NavigationItem.Listener` (реализует `FileListActivity`, страница берёт из `LocalNavigationItemListener`): `navigateTo`, `navigateToRoot`, `launchIntent`, `openPage` (страница пункта — в стек мест: «Настройки» — `PageMenuItem` с `settings/SettingsPage`, «О программе» — с `about/AboutPage`, из неё — `LicensesPage`), `closeNavigationDrawer` (закрывает нижнюю панель). `NavigationRoot` — пункты, которые сбрасывают историю. Иконка пункта — `NavigationItem.iconRes` (vector, `painterResource`).
- Режим — по ширине окна, `Configuration.isMftlrsWideWindow` (`ui/page/MftlrsPageContainer.kt`, `screenWidthDp >= 600`, без ориентации; его же проверяет `FileListActivity`): уже — нижняя панель `MftlrsRootPageContainer` на всю высоту экрана (страница `FULL`, прокрутка внутри), открывает FAB, открытие — `FileListUiState.isNavigationOpen` (переживает поворот через `onSaveInstanceState`), закрывают свайп вниз, «Назад» на корне, тап по фону и пункты; закрытие возвращает стек к корню; шире — `FileListNavigation`: панель слева во всю высоту с `MftlrsPageRoot`, отделена от экрана чертой в 1 dp, всегда видна, забирает себе левый отступ и отступы сверху и снизу (сверху список обрезан у строки состояния, снизу прокручивается под панель навигации — `MftlrsPageScope.contentPadding`), страницы пунктов — диалогом поверх. FAB видна только в узком окне, без поиска и режима выбора нескольких файлов (`FileListRoot`). Размеры строк — константы по замеру старой боковой панели на телефоне. Решение — [decisions.md](decisions.md), «Навигация: нижняя панель по кнопке…».

## Операции с файлами — `filejob/`

- `FileJob.kt` — базовый класс; реализации — в `FileJobs.kt` (~2300 строк): `ArchiveFileJob`, `CopyFileJob`, `CreateFileJob`, `DeleteFileJob`, `MoveFileJob`, `InstallApkJob`, `OpenFileJob`, `RenameFileJob`, `RestoreFileSeLinuxContextJob`, `SaveFileJob`, `SetFileGroupJob`, `SetFileModeJob`, `SetFileOwnerJob`, `SetFileSeLinuxContextJob`, `WriteFileJob`.
- `FileJobService` — foreground service `specialUse` (у `dataSync` лимит 6 часов), `Executors.newCachedThreadPool()`, wake lock и Wi-Fi lock на время работы (`util/WakeWifiLock.kt`). Прогресс — только в уведомлении (`FileJobNotificationTemplate`, `util/ForegroundNotificationManager.kt`); отдельного экрана операций нет.
- Конфликты и ошибки — диалоги в прозрачных Activity (`FileJobConflictDialogActivity`, `FileJobErrorDialogActivity`), т. к. операция может идти в фоне. Если приложение в фоне — `app/BackgroundActivityStarter.kt` показывает уведомление вместо запуска Activity.
- Открыть удалённый файл или файл из архива — `OpenFileJob`: копия в кэш `open_cache`, затем `VIEW` через `FileProvider`.
- Корзины нет: `DeleteFileJob` удаляет сразу.

## Свойства файла — `fileproperties/`

Страница `FilePropertiesPage(file)` (`FilePropertiesPage.kt`) в `windowStack` главного экрана (`FileListViewModel.showPropertiesDialog`). В узком окне — панель снизу на весь экран (`FULL`), в широком — диалог 720 dp по содержимому, не выше места (`BOUNDED`). Вкладок нет (владелец, 2026-12-02): один прокручиваемый столбец — сверху миниатюра 96 dp (`FilePropertiesThumbnail.kt`, 2026-12-04: та же модель Coil, что у списка, — `contentPath to attributes`; нет миниатюры или не загрузилась — блока нет), общие поля (`basic/FilePropertiesBasicItems.kt`: имя, папка, тип, цель ссылки, размер или обход папки, дата), под ними разделы, свёрнутые по умолчанию, в порядке: по типу файла — `image` (EXIF, размеры; SVG через androidsvg), `audio`, `video` (`MediaMetadataRetriever`), `apk` (подписи, разрешения — страница `PermissionListPage`), остальные форматы — `info` (ниже); `permission` (владелец, группа, режим, SELinux — с рекурсивной сменой через `filejob`; страницы — `FilePropertiesPermissionPages.kt`); `checksum`. Раскрытые разделы (битовая маска) и прокрутка — в хранилище записи, переживают переезд панель ↔ диалог.

- Набор разделов — по файлу при открытии (`isXxxSectionAvailable` в файле раздела).
- Файл и слежение за ним — `FilePropertiesFileViewModel` (`private` в `FilePropertiesPage.kt`, 2026-12-03): одно слежение на страницу (`Path.observeChanges()` в `file/PathChanges.kt` — Flow поверх `PathObservable`), при изменении и по `reload()` файл перечитывается, новое изменение прерывает недочитанное (`collectLatest`). Его файл — общим полям, «Разрешениям» и разделам по типу.
- Разделы изображения, аудио, видео, APK и страница разрешений APK читают данные через `rememberFilePropertiesLoad(key, version) { … }` (`FilePropertiesLoadViewModel.kt`): ViewModel в хранилище записи под своим `key`, чтение — пока раздел в композиции (раскрыт), сворачивание прерывает недочитанное, прочитанное хранится до закрытия «Свойств». `version` — `FileItem.contentVersion` (размер и дата изменения): сменилась — раздел перечитывается, как суммы. Само чтение — обычные функции без Android-жизненного цикла: `image/ReadImageInfo.kt`, `audio/ReadAudioInfo.kt`, `video/ReadVideoInfo.kt`, `apk/ReadApkInfo.kt` (`readApkInfo`; `readRequestedPermissions` — только разрешения, без подписей: не читает весь файл). Выполняются в `runInterruptible(Dispatchers.IO)` — [gotchas.md](gotchas.md), «Отмена файловых вызовов — только прерыванием потока».
- Контрольные суммы — `FilePropertiesChecksumViewModel` (корутины, `StateFlow`): при раскрытии раздела — SHA-256 с прогрессом, CRC32, MD5, SHA-1, SHA-512 — кнопкой «Посчитать …», все за один проход. Сворачивание отменяет идущий счёт (чтение блоками проверяет отмену), посчитанное хранится до закрытия «Свойств» и не пересчитывается. Размер или дата изменения файла сменились — посчитанное сбрасывается. Когда считать и отменять, решает `FilePropertiesPage` (`LaunchedEffect` по раскрытию и версии файла).
- Окна внутри «Свойств» — страницы того же `windowStack` поверх них (2026-12-02): владелец и группа (`SetPrincipalPage`), режим таблицей флажков (`SetModePage`), SELinux (`SetSeLinuxContextPage`) — `permission/FilePropertiesPermissionPages.kt`; разрешения APK (`apk/PermissionListPage.kt`); «Изменить цель» ссылки (`basic/ChangeSymbolicLinkTargetPage.kt`, замена ссылки — в ViewModel страницы, после успеха `back()`). Разделы открывают их через `openPage` (`MftlrsPageScope.open`). Владелец и группа — `SetPrincipalViewModel(type)` (`StateFlow`: список, фильтр, выбор), список — `readPrincipals(type)` (`permission/ReadPrincipals.kt`) при каждом открытии; закрытие страницы прерывает чтение. Страница под верхней уходит из композиции, поэтому «Свойства» при возврате перечитывают файл (`FilePropertiesFileViewModel.reload`, кроме первого показа).
- ViewModel разделов и страниц — в хранилище своей записи стека (`viewModel()` внутри страницы): переживают поворот, очищаются, когда запись снята.
- Раздел, строка «подпись — значение» и загрузка по `Stateful` — `FilePropertiesSection.kt`; расчёты без ресурсов (сравнение суммы, камера, выдержка) — `FilePropertiesLogic.kt`; алгоритмы сумм — `checksum/ChecksumAlgorithm.kt`, их проверяют unit-тесты.
- Остальные форматы — `info/` (2026-12-03): один раздел `FORMAT` с заголовком формата. `fileInfoFormat(file)` (`FileInfoFormat.kt`) выбирает формат по расширению и MIME, только у обычных файлов: PDF, документ (OOXML, ODF), книга (EPUB, FB2), шрифт, GPS-трек, торрент, сертификат, база SQLite, контакты, календарь, ELF, субтитры, плейлист, архив (в том числе комиксы), текст. У каждого — `FileInfoReader` (`XxxInfo.kt`): читает файл и отдаёт список `InfoField` с текстами без ресурсов (`InfoText`: строка, ресурс, число, размер, время, язык, плюрал, части через разделитель) — разбор без Android, его проверяют unit-тесты. `FileInfoSection` — ViewModel на корутинах: чтение при раскрытии, сворачивание отменяет; загруженное хранится до закрытия «Свойств». Чтение файлов — `FileInfoIo.kt` (начало файла, канал, запись ZIP, SAX без внешних сущностей, с объявленной кодировкой). Архивы — `ArchiveReader.readHeaders` (libarchive, данные пропускаются). Картинки RAW, PSD, SVG — в разделе «Изображение» (`image/ReadImageInfo.kt`, `image/PsdHeader.kt`).

## Просмотрщики — `viewer/`

- `image/` — `ImageViewerActivity`: ViewPager по картинкам папки, PhotoView для обычных и SubsamplingScaleImageView для больших картинок, полноэкранный режим (systemuihelper, insetter), удаление.
- `text/` — `TextEditorActivity` + `TextEditorViewModel`: открыть, править, сохранить (`WriteFileJob`), подтверждение при выходе и перезагрузке.
- `saveas/` — `SaveAsActivity`: приём `content://` из других приложений и сохранение через выбор папки.

## FTP-сервер — `ftpserver/`

Apache FtpServer (`FtpServer.kt`) с файловой системой `ProviderFileSystemFactory` → `ProviderFileSystemView` → `ProviderFtpFile`: раздаёт любой `Path`, в том числе сетевой. `FtpServerService` — foreground `specialUse`, держит wake lock и Wi-Fi lock. Настройки — `res/xml/ftp_server.xml` (анонимный вход, логин, пароль, порт, домашняя папка, запись). Плитка в шторке — `FtpServerTileService`.

## Настройки — `settings/`

- `Settings.kt` — все настройки как `SettingLiveData` (`SettingLiveDatas.kt`: Boolean, String, Integer, Enum, ResourceId, ParcelValue). Ключи и значения по умолчанию — `res/values/donottranslate_prefs.xml`.
- Сложные значения (хранилища, закладки, сортировка, пути) — `ParcelValueSettingLiveData`: объект → Parcel → Base64 → строка в SharedPreferences.
- Настройки отдельных папок — `PathSettings.kt`, отдельный файл SharedPreferences.
- Экран — страница `SettingsPage` на Compose (2026-12-04, без `androidx.preference`): в приложении — в стеке мест (`PageMenuItem`, как «О программе»), снаружи (`APPLICATION_PREFERENCES`) — в `SettingsActivity`: прозрачная Activity со своим стеком `SettingsHostViewModel.stack` и `MftlrsPageContainer`; стек опустел — `finish()` после ухода окна. Значения читаются из `Settings` через `observeAsState` и пишутся туда сразу; enum-настройки — порядковый номер, подписи — массивы `settings_*_entries` в том же порядке. Выбор из нескольких — меню у строки (`MftlrsSelectRow`), кодировка архивов — страница `ArchiveEncodingPage` (список — `EncodingList.kt`, общий с кодировкой FTP-сервера; кодировки — `Encodings`, один раз на процесс в фоне; строки — после сдвига страницы), смена root во время файловых операций — вопрос `ChangeRootStrategyPage`. «Рекомендации» и язык (Android 13+ — системный экран) перечитываются при каждом возврате (`LifecycleResumeEffect`). Ночной режим — `NightModeHelper.sync()` пересоздаёт Activity, страница остаётся (стек во ViewModel); язык до Android 13 — `AppCompatDelegate.setApplicationLocales`. Хранилища — страницы `StorageListPage`, `StoragePage`, `AddStoragePage` в том же стеке (`open`); стандартные папки и закладки — пока старые Activity на Views (`StandardDirectoryListActivity`, `BookmarkDirectoryListActivity`). В `settings/` также значения настроек `FileSortOptions`, `FileViewType`, `OpenApkDefaultAction`, `RootBackAction`, редактор закладки `EditBookmarkDirectoryDialogActivity`/`Fragment` (открывается из списка закладок и панели мест) и Preference экрана FTP (`PathPreference` и др.).
- Миграции при обновлении версии — `app/AppUpgrader.kt`, по `versionCode`; сейчас их нет.

## Темы — `ui/theme/`

- **Две фиксированные темы — светлая и тёмная** ([decisions.md](decisions.md)). Палитра — `values/colors_mftlrs.xml` (роли Material 3, `mftlrs_light_*`, `mftlrs_dark_*`), темы — `values/themes_mftlrs.xml`: `Theme.Mftlrs.Material3.Light`, `.Dark`, `.DayNight` (в `values-night/themes_mftlrs.xml` указывает на `.Dark`). Upstream-тема `Theme.MaterialFiles.Material3` наследует `.DayNight`, просмотрщик картинок (`…Material3.Immersive`) — `.Dark`. Compose — `MftlrsTheme` с той же палитрой ([compose.md](compose.md)).
- Манифест ссылается прямо на `Theme.MaterialFiles.Material3`, `.Material3.Translucent`, `.Material3.Immersive`; подмены темы во время работы нет.
- Светлая или тёмная — по настройке «Ночной режим» (`NightModeHelper`): как в системе, выкл., вкл., по времени, при энергосбережении.
- `color_primary_light` / `_dark` (`values/colors.xml`) — тоже палитра mftlrs: ими красятся уведомления. Вторичный текст — `color/m3_*default_color_secondary_text.xml`, переведены на `on_surface_variant` палитры. `colors_google_material3.xml` (нейтральная палитра `m3_ref_palette_*` для библиотеки) оставлен.

## Миниатюры — `coil/`

Coil 2 со своими загрузчиками: `PathAttributesFetcher` (через NIO2, сетевые файлы — по настройке `READ_REMOTE_FILES_FOR_THUMBNAIL`), `VideoFrameFetcher`, `PdfPageFetcher` (`PdfRenderer`), `AppIconFetcher` (иконки APK, appiconloader). Модель — пара `Path` и `BasicFileAttributes` (`path to attributes`), не один `Path`: загрузчики ключатся по ней.

## Отчёты о падениях

- Сейчас отчётов нет: Firebase upstream вырезан. Замена — ACRA ([decisions.md](decisions.md)). Места под неё помечены `TODO(mftlrs)`:
  - `app/build.gradle` — зависимости;
  - `app/AppInitializers.kt` — инициализация. ACRA нужно запускать как можно раньше, обычно в `Application.attachBaseContext()`, а класса `Application` нет — решить при подключении;
  - `about/AboutPage.kt` — пункта «Политика конфиденциальности» нет, на его месте `TODO(mftlrs)`. Добавить строку со ссылкой на свой `PRIVACY.md`.

## Нативный код и hidden API

- `app/CMakeLists.txt` собирает `libhiddenapi.so` и `libsyscall.so` с `-Wall -Werror`.
- `hiddenapi/HiddenApi.kt` отключает проверки hidden API при старте; аннотация `@RestrictedHiddenApi` помечает рефлексию к скрытым методам. Обёртки над API разных версий Android — `compat/`.

## Хранение данных

- БД нет. SharedPreferences по умолчанию (`Settings`) и отдельный файл для настроек папок (`PathSettings`).
- Пароли серверов — открытым текстом и попадают в резервные копии Android — [bugs.md](bugs.md).

## Ресурсы, переводы, метаданные

- 22 перевода в `res/values-*` (есть `values-ru`); RTL нет: `supportsRtl="false"`, раскладка всегда слева направо ([decisions.md](decisions.md), «Переводы»). Список языков в настройках (до Android 13; `SettingsPage`, `LocaleConfigCompat`) строится из папок `values-*` через `generateLocaleConfig`. Название `app_name` = `mftlrs` — только в `values/strings.xml`, `translatable="false"`, в локалях его нет.
- Иконка — только адаптивная, `mipmap-anydpi-v26/launcher_icon.xml`: фон — цвет `launcher_icon_color`, белая папка — `mipmap-*/launcher_icon_foreground.png`, монохромный слой — вектор. Иконки ярлыков — тоже адаптивные: серый фон и векторный значок цвета `launcher_icon_color`. `launcher_icon_color` (`values/colors.xml`) — отдельный от темы цвет `#12876A` (бирюзово-зелёный); иконки не зависят от `color_primary_light`. Тот же цвет — в `art/*.svg` и `art/generate-png.sh`. Запечённых PNG нет (адаптивные иконки — `mipmap-anydpi`). Исходники — `art/*.svg`, выгрузка PNG переднего слоя и иконки для магазина — `art/generate-png.sh` + `deploy-png.sh` (Inkscape).
- `README.md`, `PRIVACY.md`, `SECURITY.md`, `fastlane/metadata/android/en-US/*.txt` — свои, про mftlrs, с указанием «основано на Material Files». Скриншоты и картинки fastlane — пока upstream.
- Экран «О программе» (`about/`): ссылки — на форк; пункт «Основано на» — на upstream; в «Лицензиях» (`raw/licenses.xml`) первой — запись mftlrs. Правила атрибуции — [decisions.md](decisions.md), заголовки файлов — [style.md](style.md).

## CI

`.github/workflows/android.yml`: на каждый push — `./gradlew assembleDebug lintVitalRelease` на ubuntu с JDK 21, артефакт `app-debug.apk` на 10 дней.
