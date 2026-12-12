# Архитектура

Как устроен код: где что лежит и кто кого вызывает. Пути — от `app/src/main/java/me/zhanghai/android/files/`, если не указано иное. Строки кода и библиотеки по функциям — [features.md](features.md), причины решений — [decisions.md](decisions.md), ловушки — [gotchas.md](gotchas.md).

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

- **Класса `Application` нет.** Инициализация — в `app/AppProvider.kt`: ContentProvider создаётся раньше любой Activity, сохраняет глобальный `application` и вызывает по порядку `appInitializers` из `app/AppInitializers.kt`: отключение проверок hidden API (JNI `hiddenapi.c`) → отладка WebView в debug → Coil (`coil/CoilInitializer.kt`) → провайдеры ФС (`provider/FileSystemProviders.kt`), jcifs в фоне (NetBIOS, SMB1), сетевым клиентам — authenticator'ы, хранилище сертификатов FTPS и ключей SFTP → миграции настроек (`app/AppUpgrader.kt`, по `versionCode`) → LiveData на главном потоке → ночной режим → каналы уведомлений.
- Системные сервисы — глобальные `val` в `app/SystemServices.kt` (`packageManager`, `notificationManager`, `defaultSharedPreferences`, общий `okHttpClient`…). DI-фреймворка нет.
- Все Activity наследуют `app/AppActivity.kt`: применяет ночной режим (`NightModeHelper.apply`) при создании делегата AppCompat.

## Точки входа (AndroidManifest)

| Компонент | Зачем |
|---|---|
| `filelist.FileListActivity` | лаунчер, «Открыть в новом окне», выбор файла и папки внутри приложения (`OpenFileContract`, `CreateFileContract`, `OpenDirectoryContract`, `PickLinkTargetContract`) |
| `filelist.SeparateFileListActivity` | наследник `FileListActivity`, окно в своей задаче (`taskAffinity=""`, `autoRemoveFromRecents`): `VIEW` папок и архивов (MIME — в манифесте), `VIEW` + `BROWSABLE` ссылок на серверы (схемы — `storage/ServerLinks.kt`), системный выбор файла (`GET_CONTENT`, `OPEN_DOCUMENT`, `CREATE_DOCUMENT`), `VIEW_DOWNLOADS` (ярлык в `shortcuts.xml` с `targetClass`) и ярлыки папок (`createShortcutInfo`, `EXTRA_SHORTCUT`). С `NEW_TASK` — своя задача, без него (выбор с ответом) — в задаче вызвавшего; заголовок карточки «mftlrs · из <приложение>» — `setTaskDescription` по `referrer` |
| `fileaction.OpenFileActivity` | `…intent.action.OPEN_FILE` — открыть файл по пути из ярлыка на рабочем столе. В ярлыке — полное имя класса: после переноса класса старые ярлыки не откроются |
| `fileaction.EditFileActivity`, `OpenFileAsDialogActivity` | «Изменить» и «Открыть как» в системном chooser |
| `viewer.text.TextEditorActivity` | `VIEW` для `text/*`, JSON, XML, YAML, скриптов |
| `viewer.image.ImageViewerActivity` | `VIEW` для `image/*` |
| `viewer.saveas.SaveAsActivity` | `VIEW` с `content://` и `SEND` — сохранить присланный файл |
| `ftpserver.FtpServerActivity` | экран FTP-сервера; `…MANAGE_FTP_SERVER`; настройки плитки |
| `settings.SettingsActivity` | `APPLICATION_PREFERENCES` — прозрачная, внутри стек со страницей `SettingsPage` |
| `filejob.FileJobService` | foreground service `specialUse`: все операции с файлами |
| `ftpserver.FtpServerService`, `FtpServerTileService` | FTP-сервер и плитка в шторке |
| `app.AppProvider` | инициализация (см. выше) |
| `file.FileProvider` | `content://` для отдачи файлов другим приложениям (`<applicationId>.file_provider`) |
| `rikka.shizuku.ShizukuProvider` | связь с Shizuku |
| receivers | `filejob.FileJobReceiver`, `ftpserver.FtpServerReceiver` (кнопки уведомлений), `terminal.Termux$ResultReceiver` (ответ Termux) |

Остальные Activity (хосты диалогов, списки папок и закладок на Views) — [ui-inventory.md](ui-inventory.md).

Разрешения: `MANAGE_EXTERNAL_STORAGE` (при `minSdk` 30 — единственный путь к файлам), `POST_NOTIFICATIONS`, `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`, `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE_SPECIAL_USE`, `INSTALL_SHORTCUT`, `com.termux.permission.RUN_COMMAND`. `allowBackup="true"`, `usesCleartextTraffic="true"` (FTP, HTTP-WebDAV), `requestRawExternalStorageAccess`.

## Файловый бэкенд — `provider/`

- **API:** NIO2 из бэкпорта `retrofile`: импорты `java8.nio.file.*` и `java8.nio.channels.*`, не `java.nio.*`.
- **Регистрация:** `FileSystemProviders.install()` — провайдер по умолчанию `LinuxFileSystemProvider` (схема `file`), плюс `archive`; если процесс не root — ещё `content`, `document`, `ftp`, `ftps`, `ftpes`, `sftp`, `smb`, `dav`, `davs`. Тип файла по умолчанию определяет `common/AndroidFileTypeDetector`.
- **`common/`** — общая база всех провайдеров:
  - `ByteString`, `ByteStringListPath` — путь хранится байтами, а не `String`: имена в битой кодировке не ломают операции;
  - POSIX-атрибуты: `PosixFileAttributes`, `PosixFileAttributeView`, `PosixFileMode`, `PosixUser`, `PosixGroup`;
  - копирование: `CopyOptions`, `ProgressCopyOption` (прогресс для уведомлений), `ForeignCopyMove` — копирование между разными провайдерами потоками;
  - слежение за изменениями: `PathObservable`, `LocalWatchService` (inotify), `PollingWatchService` (опрос для сети);
  - поиск: `Searchable`, `WalkFileTreeSearchable`;
  - `UserActionRequiredException` — операции нужен ответ пользователя (пароль архива, доступ SAF);
  - `ServerResponses` — последний ответ сервера по `Authority` (в памяти процесса), `WriteTimeoutOutputStream` — запись с таймаутом.
- **Типовой пакет провайдера** (`ftp`, `sftp`, `smb`, `webdav`, `archive`, `document`): `XxxFileSystemProvider` (object), `XxxFileSystem`, `XxxPath`, `XxxFileAttributes` / `…AttributeView`, `XxxCopyMove`, расширения `OpenOptionsXxx…`, `PathXxx…`. У сетевых — `client/`: `Authority` (хост, порт, логин), `Authenticator` (берёт пароль из сохранённого хранилища), `Client` (соединения и операции), `FileByteChannel` (`SeekableByteChannel` поверх сети). Общая основа каналов — `common/AbstractFileByteChannel.kt`:
  - упреждающее чтение (`maxPendingReads`, `maxReadRequestSize` — свои у каждого протокола): окно растёт только при чтении подряд, сбрасывается при переходе по файлу;
  - таймаут ответа `readTimeoutMillis` (SMB, SFTP) → `IOException` с `SocketTimeoutException` в причине и `onReadTimeout()`: SMB — `Connection.close(true)`, SFTP — `Transport.die` через `ChannelAccessor`; пул затем открывает новое соединение. Срока на весь запрос нет: молчание сервера ловят таймауты сокетов клиента;
  - запись: у SMB и SFTP — несколько запросов в полёте (`maxPendingWriteBytes`, `maxWriteRequestSize`, `onWriteAsync` → `WriteResponse.await()`), у FTP и WebDAV — синхронно. Ответы ждут `close`, `size`, `truncate`, `force`, чтение и `awaitPendingWrites()`; ошибка записи всплывает на следующей операции или в `close()` — поэтому копирование закрывает поток записи до признания успеха (`ForeignCopyMove`, `SftpCopyMove`).
  - Размеры и сроки — [decisions.md](decisions.md), «Ускорение SMB и SFTP…», «Таймаут чтения SMB и SFTP…».
- **`linux/LocalLinuxLinks.kt`** — для главного экрана, в своём процессе, без root-процесса: `isLocalSymbolicLink` (`lstat`), `localRealPathOrNull` (`realpath`), `isInStorageVolume` (по строке пути), `storageVolumeRealPathOrNull` — путь вне томов, который на деле в томе (`/sdcard/…`); им пользуется `FileListViewModel.withStorageVolumePath`.
- **`linux/`** — локальная ФС без `java.io.File` и разбора `ls`: `syscall/Syscall.kt` → JNI `app/src/main/jni/syscall.c` (`stat`, `open`, `readdir`, `inotify`, `getmntent`, xattr/SELinux через libselinux…). `LocalLinuxWatchService` — inotify; `media/MediaScanner.kt` — сообщает MediaStore об изменениях.
- **`root/` + `remote/` + `aidl/`** — доступ с правами root или shell:
  - `LinuxFileSystemProvider` — `RootableFileSystemProvider`: каждый вызов идёт через `callRootable` (`root/RootablePath.kt`), по настройке `ROOT_STRATEGY`: `NEVER`, `AUTOMATIC` (root, только если путь этого требует), `ALWAYS`;
  - root-провайдер передаёт вызов по AIDL (`IRemoteFileSystemProvider` и др.) в отдельный процесс; запускает его `ShizukuFileServiceLauncher`, если Shizuku доступен, иначе `LibSuFileServiceLauncher` (`su` через libsu);
  - в том процессе `RootFileService.main()` ставит только `linux` и `archive` (`isRunningAsRoot`) и грузит код приложения через `createPackageContext(BuildConfig.APPLICATION_ID)`;
  - `remote/` — Parcelable-обёртки для передачи потоков, атрибутов, исключений через Binder.
- **`archive/`** — архивы через libarchive (JNI): чтение `archiver/ArchiveReader`, `ReadArchive`; запись `ArchiveWriter`, `WriteArchive` (используется `ArchiveFileJob`). Путь внутри архива — `createArchiveRootPath()`; пароль — `ArchivePasswordRequiredException` → `fileaction/ArchivePasswordDialogActivity`. Кодировка имён — настройка `ARCHIVE_FILE_NAME_ENCODING`.
- **`document/`** — деревья Storage Access Framework (SD-карты, USB, сторонние DocumentsProvider) по URI из `OPEN_DOCUMENT_TREE`; `resolver/ExternalStorageProviderHacks.kt` — обходы для системного провайдера. **`content/`** — отдельные `content://`-файлы из других приложений.
- **Сетевые клиенты:**
  - FTP, FTPS, FTPES — commons-net (`ftp/client/Protocol.kt`), активный и пассивный режим (`Mode.kt`). Сертификат FTPS проверяет `StoreTrustManager` (`ftp/client/CertificateStore.kt`, ставится в `Client.createClient`): принятый человеком — сразу, иначе цепочка — системой, имя — `matchesHost` (`ServerCertificate.kt`); принятые хранит `storage/FtpsCertificates` (`Client.certificateStore`), отказ — `CertificateRejectedException`. Таймауты соединения, ответа и чтения — `connectClient`, запись данных — `WriteTimeoutOutputStream`. Клиенты `PlainFtpClient` и `SecureFtpClient` (`ftp/client/AbortableFtpClient.kt`) помнят свои сокеты: `cutOff()` закрывает их из другого потока, `cutOffOnTimeout` обрывает клиент на `SocketTimeoutException` и бросает `noResponseError`; оборванный клиент в пул не возвращается, таймаут проверки `NOOP` обрывает весь пул адреса. Решения — [decisions.md](decisions.md), «Сертификат FTPS…», «Надёжность FTP и WebDAV…»;
  - SFTP — sshj + BouncyCastle (`sftp/client/SecurityProviderHelper.kt` подменяет урезанный BC Android'а); `net/schmizz/sshj/sftp/RemoteFileAccessor.java` — доступ к внутренностям sshj; ключ хоста сверяет `StoreHostKeyVerifier` (`sftp/client/HostKeyStore.kt`) по `Client.hostKeyStore` — это `storage/SftpKnownHosts` (по `host:port`; сменился — `HostKeyChangedException`, новый принимают на странице сервера). Keepalive — в `Client.connect`;
  - FTPS-сертификаты и ключи SFTP адресов без серверов забывает `forgetUnused()` — его зовёт `Storages` после правки списка;
  - SMB — smbj; список общих папок — dcerpc (`ServerService`); имена NetBIOS — jcifs-ng; `SmbWatchService` — уведомления об изменениях; `com/hierynomus/smbj/share/*Accessor.java` — доступ к внутренностям smbj;
  - WebDAV — dav4jvm + OkHttp, cookies — `webdav/client/MemoryCookieJar.kt`; `at/bitfire/dav4jvm/DavResourceAccessor.java`. Таймауты — `Client.getClient`, `NoResponseInterceptor` превращает `SocketTimeoutException` в `noResponseError`. Запись потоком — `putCompat` (`DavResourceCompat.kt`): копирование пишет в `okio.Pipe`, PUT читает её в потоке OkHttp; сбой или отмена записи обрывает запрос (`call.cancel()`) и отмечает адрес (`Client.onUploadAborted`) — удаление недописанного повторяется, пока сервер отвечает «423 Locked».

## Хранилища — `storage/`

- `Storage.kt` — абстрактный Parcelable: `id`, `customName`, `path`, `linuxPath`, `iconRes`, `isVisible` (показывать в панели мест), `isRemovable` (встроенные — только скрыть), `createIntent`, `withSettings(customName, isVisible)`. Наследники:
  - встроенные — `DeviceStorage.kt` (`FileSystemRoot` — `/`, `PrimaryStorageVolume` — внутренняя память), `ExternalStorageVolumes` (SD и USB одной записью; подключённые тома — `mountedExternalStorageVolumes` по `StorageVolumeListLiveData`, в панели мест каждый отдельно; SD от USB публичным API не отличить), `AndroidAppDirectory` (Android/data и obb, по умолчанию скрыты; `getAccess()` — напрямую, через Shizuku, через `su` — тот же выбор, что у `RootFileService`, — иначе системные «Файлы» или никак);
  - добавленные — `DocumentTree` (SAF), `FtpServer`, `SftpServer`, `SmbServer`, `WebDavServer` — серверы вместе с паролями.
- Список хранится в `Settings.STORAGES` (по умолчанию все встроенные); правки — `Storages.kt` (add, replace, move, remove). `*ServerAuthenticator.kt` отдают сетевым клиентам пароль по `Authority` из сохранённых хранилищ.
- Экраны — страницы на Compose в стеке настроек и мест: список `StorageListPage` (порядок — `ui/compose/MftlrsReorder.kt`), хранилище `StoragePage` (имя, путь, видимость, удаление: в узком окне подтверждение на месте, в широком — `RemoveStoragePage`), `AddStoragePage` (папка — `OpenDocumentTree` прямо со страницы).
- Формы серверов — `<Протокол>ServerPage(storageId)`: `null` — добавление (поверх `AddStoragePage`, после добавления — `backPast(AddStoragePage)`), иначе «Параметры подключения» со страницы хранилища (какую форму открыть — `connectionSettingsPage` в `StoragePage.kt`). SMB — сначала `LanSmbServerListPage` (поиск в сети), с неё — `SmbServerPage(host = …)`.
  - общее — `ServerForm.kt` (`ServerFormContent`: соединение, кнопки, поля, проверка хоста и порта); логика без Android — `ServerAddress.kt` (ссылка в поле адреса → части, путь, имя по умолчанию; тесты);
  - проверка соединения — `ServerConnectionViewModel`: `checkConnection` у `provider/{ftp,sftp,smb,webdav}/client/Client.kt` — новое соединение мимо пула, пароль прямо из формы; ответ — `ServerCheckResult` (файл ли путь, место, время короткого запроса), ошибка — `FileSystemException` провайдера → `ServerConnectionProblem` по цепочке причин, подсказки о сети — по `PhoneNetwork`;
  - ключ SFTP из файла — `SftpPrivateKeyViewModel`; кодировка FTP — `FtpEncodingPage` (список — `settings/EncodingList.kt`, выбор — `backWithResult`).
- Ссылки на серверы из других приложений — `ServerLinks.kt` (чистые функции, тесты `ServerLinksTest`): `parseServerLink` (схема → тип, порт по умолчанию, домен SMB из «ДОМЕН;user»), `findServerLinkCandidate` (тот же протокол, адрес, порт; несколько учётных записей на адресе — `null`). Принимает `FileListViewModel.start()`: сервер есть — `findServerLinkPath` и `resetTo`, нет — папка по умолчанию и `createFormPage()` (`<Протокол>ServerPage(link = …)`) в `navigationStack`. Форма раскладывает ссылку один раз (`ServerLinkEffect`), после добавления — `serverLinkOnSaved` → `FileListViewModel.openAddedServer` (закрыть панель, `navigateToRoot`, файл — `revealPath`).
- Путь — файл, а не папка: `checkConnection` возвращает это (FTP — `mlistFileCompat`, SFTP — `statExistence`, SMB — `STATUS_NOT_A_DIRECTORY`, WebDAV — `resourcetype` ответа о себе) → `ServerConnected` с родительской папкой и `fileName`. На главном экране — `filelist/data/DirectoryFiles.kt`: папка не прочиталась, а сервер ответил (`ServerConnectionProblem` — `NO_FOLDER` или `OTHER`, не сеть) — `isRegularFile()`, файл — `PathIsFileException` → `FileListViewModel.onFileListChanged` → `TrailData.replaceFileWithParent()` и подсветка файла. Без этих проверок протоколы путают файл с папкой: WebDAV — `findCollectionMembers` бросает, если ответ о себе не коллекция; FTP — `listDirectory` проверяет итоговый ответ MLSD. Старый FTP без `MLST` отдаёт по файлу `LIST` с успехом — такой путь-файл не распознаётся.
- Место и последний ответ сервера на странице хранилища: место — `StorageSpaces.kt` (`isStorageSpaceSupported`, `readStorageSpace`: SMB — `SmbShareFileAttributes`, SFTP — `statvfs@openssh.com` (`sftp/client/Client.getSpace`), WebDAV — квота RFC 4331 (`webdav/client/Client.getSpace`), FTP — нет, локальные — `localStorageSpace`, её же считает панель мест), держит `StorageSpaceViewModel`. «Последний ответ … · N мс» — `provider/common/ServerResponses`: туда пишут клиенты при удачных запросах (время короткого — ещё и в мс). ↻ — `ServerConnectionViewModel.connect`; неудача — `ServerConnectionError.timeMillis`. В панели мест второй строкой у сервера — протокол (`serverProtocolName`, временно).
- Поиск SMB в сети — `LanSmbServerSearch.search(addresses)` (Flow `LanSmbServerFinding`): служба Computer Browser и опрос NetBIOS по адресам (блокирующие вызовы jCIFS — на `Dispatchers.IO.limitedParallelism`); на Android 14+ рядом mDNS — `LanSmbMdnsSearch` (`_smb._tcp` через `NsdManager`, адреса — `registerServiceInfoCallback`). Находки сводит в строки `mergeLanSmbServers` (`LanSmbServers.kt`, тесты `LanSmbServersTest`): одна строка на адрес, имя и хост — от NetBIOS, иначе от mDNS. Держит поиск `LanSmbServerSearchViewModel` страницы (уходит страница — поиск отменяется): сначала сеть телефона, потом поиск по её подсети. Решение — [decisions.md](decisions.md), «Поиск SMB: mDNS…».
- Сеть телефона — `PhoneNetwork.read()` (не в главном потоке, не бросает): сеть трафика mftlrs (`activeNetwork`, под VPN — Wi-Fi или кабель среди `allNetworks`), адрес и префикс — `LinkProperties`; забирает ли VPN локальные адреса — по маршруту UDP-сокета (`isRoutedThroughVpn`, то же для адреса сервера); частный DNS — `privateDnsServerName`; точка доступа на телефоне — по имени интерфейса, без гарантии; иначе — любой частный адрес (`getLocalAddress`). Подсеть и адреса поиска — `Ipv4Subnet` (тесты).
- Тома системы (SD, USB) — `StorageVolumeListLiveData` по `StorageManager`: только тома, о которых сообщила система.

## Главный экран — `filelist/`

Три уровня:

- `filelist/` — `FileListActivity` (и `SeparateFileListActivity`), `FileListViewModel` (с `FileListUiState`, `FileListEvent`), `FileListUiLogic.kt` (чистые расчёты), `FileListIntents.kt`, `FileListPermissions.kt`, `FileListLaunch.kt`;
- `filelist/ui/` — всё на Compose: `FileListRoot`, `FileListScreen`, `FileListContent`, `FileListItems`, `FileListTopBar`, `FileListBreadcrumbs`, `FileListFolderTransition`, `FileListBottomBar`, `FileListSelectionIsland`, `FileListFab`, `FileListNavigation`, `ExitConfirmation`, `FileItemListener`; окна экрана — страницы в `filelist/ui/page/` (`*Page.kt`, ниже «Окна и страницы»);
- `filelist/data/` — данные экрана:
  - чтение папки и поиск — `DirectoryFiles.kt`, `SearchFiles.kt` (Flow);
  - `TrailData`/`TrailLiveData` — цепочка пути с прокруткой каждой папки и стек прыжков (поиск возврата — `JumpSearch`); точка входа `entryPath` (место из панели, `navigateToRoot`, прыжок, путь извне): `canNavigateUp` — не выше корня хранилища входа; `exitsAtStart` — окно ради папки (`FileListLaunch`: ярлык, другое приложение, выбор) — в начальной папке «Назад» выходит; `leaveTo` — уход крошкой выше места или местом из панели; `canNavigateBack` — итог для `BackHandler`. Решения — [decisions.md](decisions.md), «„Назад“ после прыжка», «Крошки-ссылки, реальный путь, „Назад“ и окна по способу открытия»;
  - `BreadcrumbData`/`BreadcrumbLiveData` — крошки: корень — ближайший корень хранилища на пути из `NavigationRootMapLiveData` (места и скрытый Root), `root` даёт значок первой крошки и имя в заголовке; `linkIndexes` — крошки-ссылки (`FileListViewModel` проверяет цепочку `isLocalSymbolicLink` в фоне при каждой её смене), `isBelowLink` — пункт «Перейти к реальному пути»; `archiveIndexes` — корни архивов, по пути, без ФС;
  - `FileItemSet`, `PasteState`, `PickOptions`, `SearchState`, `CreateArchiveType`, `LastPickDirectories`, LiveData вида и сортировки.

Снаружи `filelist/` используют только `FileListActivity` — как экран выбора папки или файла (`settings/`, `storage/`, `viewer/saveas/`). Общее для разных экранов лежит не здесь: расширения `Path` и `FileItem` (`name`, `toUserFriendlyString`, `isRemotePath`…) и слежение за путём (`Path.observeChanges`, `file/PathChanges.kt`) — в `file/`; `FileSortOptions`, `FileViewType`, `OpenApkDefaultAction` — в `settings/`; `OpenFileActivity`, `EditFileActivity`, «Открыть как» — в `fileaction/`.

- `FileListActivity` — без фрагментов, View и разметки, MVVM:
  - `setContent { FileListRoot(...) }` (`filelist/ui/FileListRoot.kt`): `FileListNavigation` (в широком окне — постоянная панель мест слева), внутри неё `FileListScreen` — раскладка из слотов; отступы под системные панели — `windowInsets` из слушателя insets на `android.R.id.content` (там же флаги `layoutInStatusBar`, `layoutInNavigation`), клавиатура — отдельно `imeInset` ([gotchas.md](gotchas.md), «Отступы под системные панели на главном экране», «Клавиатура на главном экране»);
  - `FileListRoot` собирает `FileListViewModel.uiState` через `collectAsStateWithLifecycle`, каждая часть (`Content`, `TopBar`, `SelectionBar`, `BottomBar`) — в свой composable; действия Compose вызывают методы ViewModel напрямую, `FileItemListener` списка реализует ViewModel;
  - «Назад» — `BackHandler` в `FileListRoot`, срабатывает первым последний: подтверждение выхода (`FileListExitConfirmation`, только при `FileListUiState.asksOnExit` и не при выборе), вверх по крошкам (`navigateBack`), поиск, режим выбора нескольких файлов. Меню (`DropdownMenu`) — свои окна, «Назад» закрывают сами; нижние панели (`PageSheet`) — со своим `BackHandler`, который появляется позже и потому срабатывает первым. Решение — [decisions.md](decisions.md), «„Назад“ в корне…»;
  - окна экрана — стеки страниц во `FileListViewModel`: `windowStack` — разовые модальные окна («+», «Создать ссылки здесь», «Копировать путь», «Битая ссылка», «Закрыть mftlrs?», переименование, «Перейти к…», архив, удаление, замена, APK, ярлык, «Свойства»; открываются `reset(страница)`), `viewSortStack` — окно у кнопки «Вид и сортировка», `permissionStack` — объяснение разрешения поверх остальных, `navigationStack` — места. Показывают их `MftlrsPageContainer` в `FileListRoot`, стек мест — `MftlrsRootPageContainer` и `MftlrsPageRoot` (ниже, «Панель мест»); страницы берут `FileListViewModel` из `LocalFileListViewModel`, действия пунктов мест — из `LocalNavigationItemListener`, оба ставит `FileListRoot`;
  - создать файл или папку — «+» верхней панели: `FileListViewModel.openCreate` открывает `CreatePage` (при выборе папки и сохранении для другого приложения — сразу `CreateNamePage`), результат — `onCreateOk`; при выборе для другого приложения — `CreateButton`: только «Новая папка» или ничего. FAB (`FileListFab`) открывает нижнюю панель мест;
  - режим выбора нескольких файлов — флаг `FileListViewModel.isSelectionMode`, отдельно от выделения (`FileItemSet`). Включают кнопка-переключатель (`FileListTopBarAction.SELECT`), любое выделение (`selectFiles(…, true)`) и Ctrl+A; выключают `stopSelectionMode` («Назад», кнопка, смена списка) и действие, снявшее последние отметки (`deselectAfterAction`). Смена списка снимает выделение (`endSelectionForNewList`): смена папки (`onCurrentPathChanged` по `lastPath`), тап по месту, открытие и закрытие поиска, новый запрос. Отмеченное в поиске из разных папок перед операцией чистит `makePathListForJob` → `pathsWithoutNested`. Флаг — в `FileListUiState.Content.isSelectionMode`, `TopBar.isSelectionMode`, `SelectionBar.isVisible`; действия — в островке `FileListSelectionIsland`. «Выбрать все» — переключатель `toggleSelectAll` со снимком `selectAllSnapshot` (`SelectionBar.isAllSelected`); после входа через Ctrl+A его нет (`isSelectionStartedBySelectAll`). При выборе нескольких файлов для другого приложения режим постоянный (`isSelectionPersistent`, `SelectionBar.isPersistent`): включается в `start()`, `BackHandler` режима выключен, кнопки-переключателя нет, FAB поднята над островком. Тап в режиме отмечает только выбираемое (`isFileSelectable`), остальное открывается. Решения — [decisions.md](decisions.md), «Выделение: действия в островке внизу…», «Выбор нескольких файлов для другого приложения…»;
  - элемент списка (`FileListItems.kt`, `FileItemContainer`): тап — открыть, в режиме выбора — отметить; меню — `FileItemMenuContent`. Долгое нажатие поднимает элемент над затемнённым экраном: слой `ui/compose/MftlrsContextMenu.kt` (`MftlrsContextMenuHost` вокруг `FileListNavigation` в `FileListRoot`, под окнами-страницами). Правая кнопка мыши (`contextMenuPointer`) — `DropdownMenu` у места нажатия, без подъёма. Пункты меню запоминаются при открытии (`shownMenu`), иначе после «Выбрать» закрывающееся меню меняло бы размер;
  - в Activity — только состояния элементов Compose: `LazyGridState` списка (позицию ViewModel получает через `snapshotFlow` → `scrollPosition`, она уходит в `TrailData` при переходе), `TextFieldState` поля имени файла и флаг его фокуса; при повороте и выгрузке процесса — `onSaveInstanceState` (с ними — флаг панели мест);
  - в `repeatOnLifecycle(STARTED)` Activity собирает `FileListEvent` и выполняет: тосты, интенты из `FileListIntents.kt` (открыть, поделиться, установить APK, новое окно, результат выбора), буфер обмена, Termux (`terminal/Termux.kt`; пункт меню — только при `Termux.isReady`, ответ принимает `Termux.ResultReceiver`), ярлык;
  - `NavigationItem.Listener` реализует Activity и передаёт действия панели мест во ViewModel; сочетания клавиш — `onKeyShortcut` → `FileListViewModel.onKeyShortcut`;
  - разрешения — `FileListPermissions.kt` (лаунчеры `registerForActivityResult`). Доступ ко всем файлам — при каждом `onResume`, пока его нет: `PermissionRationalePage` в `permissionStack` (ответ — `FileListEvent.PermissionRationaleResult`, «Назад» — отказ); в папке тома без доступа вместо списка — «Нет доступа к файлам» (`Content.isStorageAccessMissing`, кнопка — `FileListEvent.RequestAllFilesAccess`). Уведомления (13+) — два раза и хватит (`Settings.NOTIFICATION_PERMISSION_REQUEST_COUNT`): системное окно при первом запуске, объяснение при первой фоновой операции (`FileListEvent.FileJobStarted`); дальше — пункт в `SettingsPage` (`createAppNotificationSettings`).
- `FileListViewModel` — состояние экрана `uiState` (`StateFlow<FileListUiState>`, `WhileSubscribed(5 с)`: LiveData ниже наблюдаются через `asFlow`, пока есть подписчик, — иначе папка перечитывалась бы в фоне). Файлы фильтрует и сортирует `updateFiles`, пункты панелей — `updateSelectionBar`, `updateBottomBar`; сами расчёты — чистые функции в `FileListUiLogic.kt` (их проверяют unit-тесты, [testing.md](testing.md)). Действия: `start(intent, callingPackage, launch)` — путь и режим выбора из интента, поиск с задержкой (`delay`), `onTopBarAction`, `onSelectionAction`, `onBottomBarAction`, `openFile` (режим выбора, APK по настройке, папка или архив, иначе интент), результаты окон, сочетания клавиш. Задачи `FileJobService` запускает сама через `application`-контекст. Источники: `TrailLiveData`, текущий путь, список (`_fileList`, ниже), `FileItemSet`, `PasteState`, `PickOptions`, вид и сортировка — общие или для папки (`FileViewSortPathSpecificLiveData`, `settings/PathSettings.kt`; «Только для этой папки» после изменений возвращает общие к снимку при открытии окна — `ViewSortOpening`, `viewSortDefaultsToRestore`).
- Заголовок (`FileListTopBar`): имя хранилища — корень крошек (`BreadcrumbData.root`, иначе имя первой крошки), под ним свободное место — `TopBar.storageSpace` (`NavigationRoot.readSpace` в фоне; у Root нет — `isStorageSpaceSupported`; обновление при переходах не чаще раза в минуту, сразу — после фоновой операции (`FileJobService.jobFinishes`) и по «Обновить»; `hasStorageSpace` держит пустую строку до ответа). «N папок, M файлов» — последний элемент сетки (`COUNTS_ITEM_KEY` в `FileListContent`), не в режиме выбора.
- Список — `FileListViewModel._fileList` (`StateFlow<Stateful<List<FileItem>>>`): путь и поиск → `flatMapLatest` — новая папка или запрос прерывают недочитанное. Папка — `Path.directoryFiles` (`filelist/data/DirectoryFiles.kt`): читается сразу, по «Обновить» (`fileListReloads`) и по изменению (`Path.observeChanges`); изменения, пока экран не собирает список (`isFileListShown` — `subscriptionCount` у `_fileList`), только отмечаются и перечитываются при возврате. Поиск — `Path.searchFiles` (`SearchFiles.kt`): найденное частями, без слежения. Блокирующие вызовы — в `runInterruptible(Dispatchers.IO)` ([gotchas.md](gotchas.md), «Отмена файловых вызовов…»).
- Листание папок (настройка `Settings.FILE_LIST_FOLDER_SWIPE`, по умолчанию выключена; выключена — ни кэша, ни слоя). Кэш списков — `FileListViewModel.fileListCache`: прочитанное (`Success`) папок ряда крошек (`TrailData.trail`), лишнее выбрасывается при каждой смене папки. Папка из кэша — `directoryFiles(…, cachedFiles)`: сразу `Success(кэш)`, первое чтение — без `Loading` (без индикатора обновления); прокрутка — `pendingState`, у папки без своей — с начала (`isCachedFileListPending`). Сдвиг экрана — `filelist/ui/FileListFolderTransition.kt` вокруг `FileListContent`: тап по крошке из кэша (`hasCachedFileList`) → `slide` с данными прежней папки (`FolderTransitionOutgoing`: `Content` и прокрутка) — второй `FileListContent` со своим `LazyGridState`, только на время сдвига, без касаний и TalkBack; он встаёт поверх на месте ещё до перехода, новая папка под ним скрыта. «Назад» и открытие папки (`FileItemListener.openFile` в обёртке) — `expectShift`, сдвигается только новая папка. Сдвиг начинается в `SideEffect`, когда `Content.directory` стал другим, — в том же кадре; не дождались за 1 с — без сдвига. Решение — [decisions.md](decisions.md), «Листание папок свайпом по крошкам».
- Режим выбора (`PickOptions.Mode`: `OPEN_FILE`, `CREATE_FILE`, `OPEN_DIRECTORY`) — приложение работает как системный выбор файла для других приложений. `OPEN_ANY` — свой: цель новой ссылки из «+» (`FileListActivity.PickLinkTargetContract`, `ACTION_PICK_LINK_TARGET`), только в хранилище `PickOptions.sameStorageAs`.

## Окна и страницы — `ui/page/`

Все окна поверх экрана — страницы в стеке; стек показан в контейнере по ширине окна. Решение — [decisions.md](decisions.md), «Окна и страницы: одна система»; что ещё не перенесено — [todo.md](todo.md); элементы — [compose.md](compose.md).

- `MftlrsPage` — страница: `Parcelable` data class или object, параметры — поля (id и пути), `title()`, `height(isWide)` (`CONTENT`, `BOUNDED` или `FULL`), `dialogWidth` (ширина в широком окне), `scrimAlpha`, `hasCancel`, `MftlrsPageScope.Content()`. От контейнера — `MftlrsPageScope`: `isWide`, `open`, `back`, `backPast(page)` (назад вместе с этой страницей), `backWithResult(result)` и `PageResultEffect` (страница поверх отдаёт выбор той, что её открыла), `close`, `contentPadding`.
- `MftlrsPageStack` — стек без Compose (`StateFlow` записей «id + страница»), лежит там, где окно открывают (обычно ViewModel); id записи растёт — по нему контейнер понимает направление; результаты страниц — `results`, снимаются вместе с записью. Unit-тест — `MftlrsPageStackTest`.
- `MftlrsPageContainer` — окно стека: уже 600 dp — `PageSheet` (панель снизу, слой в окне экрана), шире — `PageDialog` (окно `Dialog` во весь экран со своими затемнением и анимацией) или, если у стека есть якорь (`MftlrsPageAnchor` на кнопке), `PagePopover` — слой под кнопкой без затемнения. Внутри — `PageLayout`: шапка `PageHeader`, сдвиг, затухание, высота и ширина по одной доле перехода `PageTransition` (ширина у диалога и окна у кнопки — по `dialogWidth` каждой страницы); `CONTENT` — в `verticalScroll` контейнера над панелью навигации и клавиатурой; `FULL` — над клавиатурой, а под панель навигации прокручивается сама по `contentPadding`. Один «Назад» на контейнер; смена страницы и закрытие снимают фокус.
- Стек с постоянным корнем (места): `MftlrsRootPageContainer` — в широком окне показывает только страницы глубже корня (диалог, закрыть — `backToRoot`), в узком — весь стек в панели снизу, если её открыли (`isRootOpen`) или в стеке есть страницы глубже (тогда сам ставит `onRootOpenChange(true)`). Корень в широком окне рисует `MftlrsPageRoot` в постоянной панели: без шапки, «Назад» и закрытия, `isWide = true`; появляется кадром позже, чтобы запись не была в двух местах сразу. Хранилища записей и учёт записей на экране (`PageEntryStores`) у окна и постоянной панели общие, `SaveableStateHolder` — свой.
- Состояние записи — `PageEntryState`: `SaveableStateHolder` (ключ «id стека:id записи») и своё хранилище ViewModel; снимается, когда записи нет ни в стеке, ни на экране. Поля, которые должны пережить смену ширины, — `rememberMftlrsPageTextFieldState` / `rememberMftlrsPageState` / `rememberMftlrsPageObject`, не `rememberSaveable` ([gotchas.md](gotchas.md), «`rememberSaveable` в странице теряется при смене ширины»).
- Ширина изменилась без пересоздания Activity (DeX, split screen) — контейнер пропускает кадр без страниц и показывает их в новом виде.
- Стеки переживают пересоздание Activity (ViewModel), выгрузку процесса — нет: окна закрыты.
- Превью: `Content()` берёт экран, состояние записи и действия, `private fun XxxPageContent(...)` только рисует по простым значениям. Превью в конце файла страницы (`@PreviewLightDark`) рисуют `XxxPageContent` в `PagePreview` (`ui/page/PagePreview.kt`) — окно без стека.

## Панель мест — `navigation/`

- Состав — `NavigationItems.kt`, `navigationItems`: видимые хранилища и тома → «Добавить хранилище» → стандартные папки → закладки → меню (FTP-сервер, Настройки, О программе).
- Список — корень стека мест `FileListViewModel.navigationStack`: страница `NavigationPage` (`filelist/ui/page/NavigationPage.kt`, `FULL`) из `NavigationItemListLiveData`, прокрутка — `rememberMftlrsPageObject`. Действия идут в `NavigationItem.Listener` (реализует `FileListActivity`, страница берёт из `LocalNavigationItemListener`): `navigateTo`, `navigateToRoot`, `launchIntent`, `openPage` (страница пункта — в стек мест: `PageMenuItem` с `settings/SettingsPage` или `filelist/ui/page/about/AboutPage`, из неё — `LicensesPage`; карандаш у хранилища и «Добавить хранилище…» — страницы `storage/`), `closeNavigationDrawer` (закрывает нижнюю панель). `NavigationRoot` — пункты, которые сбрасывают историю. Иконка пункта — `NavigationItem.iconRes`.
- Режим — по ширине окна, `Configuration.isMftlrsWideWindow` (`ui/page/MftlrsPageContainer.kt`, `screenWidthDp >= 600`):
  - уже — нижняя панель `MftlrsRootPageContainer` на всю высоту, открывает FAB, открытие — `FileListUiState.isNavigationOpen` (переживает поворот через `onSaveInstanceState`); закрытие возвращает стек к корню. FAB — только в узком окне, без поиска и режима выбора (`FileListRoot`);
  - шире — `FileListNavigation`: постоянная панель слева во всю высоту с `MftlrsPageRoot`, забирает себе левый, верхний и нижний отступы (снизу список прокручивается под панель навигации — `contentPadding`); страницы пунктов — диалогом поверх.
  - Решение — [decisions.md](decisions.md), «Навигация: нижняя панель по кнопке…».

## Операции с файлами — `filejob/`

- `FileJob.kt` — базовый класс; реализации — в `FileJobs.kt`: `ArchiveFileJob`, `CopyFileJob`, `CreateFileJob`, `DeleteFileJob`, `MoveFileJob`, `InstallApkJob`, `OpenFileJob`, `RenameFileJob`, `RestoreFileSeLinuxContextJob`, `SaveFileJob`, `SetFileGroupJob`, `SetFileModeJob`, `SetFileOwnerJob`, `SetFileSeLinuxContextJob`, `WriteFileJob`.
- `FileJobService` — foreground service `specialUse` (у `dataSync` лимит 6 часов), `Executors.newCachedThreadPool()`, wake lock и Wi-Fi lock на время работы (`util/WakeWifiLock.kt`). Прогресс — только в уведомлении (`FileJobNotificationTemplate.kt`, `util/ForegroundNotificationManager.kt`); экрана операций нет.
- Скорость и оставшееся время — `TransferSpeed` в `TransferInfo`: байты считаются только между `onTransferStart` и `onTransferEnd`; уведомление постится из колбэка прогресса и раз в секунду с таймера `FileJob.setProgressTick` (общий поток `FileJob.ProgressTick`), чтобы «Нет данных N с» шёл и без новых байт. Текст свёрнутого и развёрнутого (`BigTextStyle`, `bigText` у `postNotification`) уведомления склеивает `TransferText.kt` (размеры — `FileSize.formatHumanReadableShort`). Пока открыто окно ошибки или конфликта — `TransferInfo.awaitingAnswer` («Ждёт ответа», пост сразу, мимо `postNextNotification`). Байты неудачной попытки `copyOrMove` откатывает `rollBackTransferredSize`. Уведомления — только через `FileJob.showNotification`: под блокировкой с флагом конца задачи, иначе таймер мог бы показать уведомление после `cancel`.
- Конфликты и ошибки — диалоги в прозрачных Activity (`FileJobConflictDialogActivity`, `FileJobErrorDialogActivity`), т. к. операция может идти в фоне. Если приложение в фоне — `app/BackgroundActivityStarter.kt` показывает уведомление вместо запуска Activity.
- Открыть удалённый файл или файл из архива — `OpenFileJob`: копия в кэш `open_cache`, затем `VIEW` через `FileProvider`.
- Корзины нет: `DeleteFileJob` удаляет сразу.

## Свойства файла — `fileproperties/`

Страница `FilePropertiesPage(file)` (`FilePropertiesPage.kt`) в `windowStack` главного экрана (`FileListViewModel.showPropertiesDialog`): в узком окне — `FULL`, в широком — `BOUNDED`. Один прокручиваемый столбец ([decisions.md](decisions.md), «„Свойства“ без вкладок…»): миниатюра (`FilePropertiesThumbnail.kt`, та же модель Coil, что у списка, — `path to attributes`; не загрузилась — блока нет), общие поля (`basic/FilePropertiesBasicItems.kt`), под ними свёрнутые разделы: по типу файла — `image` (EXIF, размеры; SVG через androidsvg), `audio`, `video` (`MediaMetadataRetriever`), `apk`, остальные форматы — `info`; затем `permission` и `checksum`. Раскрытые разделы и прокрутка — в хранилище записи, переживают переезд панель ↔ диалог.

- Набор разделов — по файлу при открытии (`is…SectionAvailable` в файле раздела).
- Файл и слежение за ним — `FilePropertiesFileViewModel` (`private` в `FilePropertiesPage.kt`): одно слежение на страницу (`Path.observeChanges()`), при изменении и по `reload()` файл перечитывается (`collectLatest`). Его файл получают общие поля, «Разрешения» и разделы по типу.
- Разделы изображения, аудио, видео, APK и страница разрешений APK читают данные через `rememberFilePropertiesLoad(key, version) { … }` (`FilePropertiesLoadViewModel.kt`): чтение — пока раздел раскрыт, сворачивание прерывает недочитанное, прочитанное хранится до закрытия «Свойств»; `version` — `FileItem.contentVersion` (размер и дата изменения). Само чтение — обычные функции: `image/ReadImageInfo.kt`, `audio/ReadAudioInfo.kt`, `video/ReadVideoInfo.kt`, `apk/ReadApkInfo.kt` (`readApkInfo`; `readRequestedPermissions` — только разрешения, без подписей). Выполняются в `runInterruptible(Dispatchers.IO)`.
- Контрольные суммы — `checksum/FilePropertiesChecksumViewModel`: при раскрытии — SHA-256 с прогрессом, остальные — кнопкой, все за один проход; сворачивание отменяет счёт, смена размера или даты сбрасывает посчитанное. Когда считать и отменять, решает `FilePropertiesPage` (`LaunchedEffect` по раскрытию и версии файла). Алгоритмы — `checksum/ChecksumAlgorithm.kt` (unit-тесты).
- Окна внутри «Свойств» — страницы того же `windowStack`: владелец и группа (`SetPrincipalPage`, `SetPrincipalViewModel`, список — `permission/ReadPrincipals.kt`), режим (`SetModePage`), SELinux (`SetSeLinuxContextPage`) — `permission/FilePropertiesPermissionPages.kt`, смена — через `filejob`; разрешения APK — `apk/PermissionListPage.kt`; «Изменить цель» ссылки — `basic/ChangeSymbolicLinkTargetPage.kt`. Разделы открывают их через `MftlrsPageScope.open`. Страница под верхней уходит из композиции, поэтому «Свойства» при возврате перечитывают файл (`FilePropertiesFileViewModel.reload`, кроме первого показа).
- ViewModel разделов и страниц — в хранилище своей записи стека (`viewModel()` внутри страницы).
- Раздел, строка «подпись — значение» и загрузка по `Stateful` — `FilePropertiesSection.kt`; расчёты без ресурсов — `FilePropertiesLogic.kt` (unit-тесты).
- Остальные форматы — `info/`: один раздел с заголовком формата. `fileInfoFormat(file)` (`FileInfoFormat.kt`) выбирает формат по расширению и MIME, только у обычных файлов (PDF, документы, книги, шрифты, треки, торренты, сертификаты, SQLite, контакты, календари, ELF, субтитры, плейлисты, архивы, текст). У каждого — `FileInfoReader` (`XxxInfo.kt`): читает файл и отдаёт `InfoField` с текстами без ресурсов (`InfoText`) — разбор без Android, его проверяют unit-тесты. `FileInfoSection` — ViewModel: чтение при раскрытии, сворачивание отменяет. Чтение файлов — `FileInfoIo.kt` (начало файла, канал, запись ZIP, SAX без внешних сущностей). Архивы — `ArchiveReader.readHeaders`. Картинки RAW, PSD, SVG — в разделе «Изображение» (`image/ReadImageInfo.kt`, `image/PsdHeader.kt`).

## Просмотрщики — `viewer/`

- `image/` — `ImageViewerActivity`: ViewPager по картинкам папки, PhotoView для обычных и SubsamplingScaleImageView для больших картинок, полноэкранный режим (systemuihelper, insetter), удаление.
- `text/` — `TextEditorActivity` + `TextEditorViewModel`: открыть, править, сохранить (`WriteFileJob`), подтверждение при выходе и перезагрузке.
- `saveas/` — `SaveAsActivity`: приём `content://` из других приложений и сохранение через выбор папки.

## FTP-сервер — `ftpserver/`

Apache FtpServer (`FtpServer.kt`) с файловой системой `ProviderFileSystemFactory` → `ProviderFileSystemView` → `ProviderFtpFile`: раздаёт любой `Path`, в том числе сетевой. `FtpServerService` — foreground `specialUse`, держит wake lock и Wi-Fi lock. Настройки — `res/xml/ftp_server.xml` (анонимный вход, логин, пароль, порт, домашняя папка, запись). Плитка в шторке — `FtpServerTileService`.

## Настройки — `settings/`

- `Settings.kt` — все настройки как `SettingLiveData` (`SettingLiveDatas.kt`: Boolean, String, Integer, Enum, ResourceId, ParcelValue…). Ключи и значения по умолчанию — `res/values/donottranslate_prefs.xml`.
- Сложные значения (хранилища, закладки, сортировка, пути) — `ParcelValueSettingLiveData`: объект → Parcel → Base64 → строка в SharedPreferences.
- Настройки отдельных папок — `PathSettings.kt`, отдельный файл SharedPreferences.
- Экран — страница `SettingsPage` на Compose: в приложении — в стеке мест (`PageMenuItem`), снаружи (`APPLICATION_PREFERENCES`) — в `SettingsActivity` со своим стеком `SettingsHostViewModel.stack` и `MftlrsPageContainer`; стек опустел — `finish()`. Решение — [decisions.md](decisions.md), «Настройки: страница стека мест…».
  - значения читаются из `Settings` через `observeAsState` и пишутся сразу; enum — порядковый номер, подписи — массивы `settings_*_entries` в том же порядке;
  - выбор из нескольких — `MftlrsSelectRow`; кодировка архивов — `ArchiveEncodingPage` (список — `EncodingList.kt`, общий с FTP; кодировки — `Encodings`, один раз на процесс в фоне); смена root во время файловых операций — `ChangeRootStrategyPage`;
  - «Рекомендации» и язык перечитываются при каждом возврате (`LifecycleResumeEffect`); ночной режим — `NightModeHelper.sync()` пересоздаёт Activity, страница остаётся (стек во ViewModel); язык до Android 13 — `AppCompatDelegate.setApplicationLocales`;
  - хранилища — страницы `storage/` в том же стеке; стандартные папки и закладки — старые Activity на Views (`StandardDirectoryListActivity`, `BookmarkDirectoryListActivity`).
- Ещё в `settings/`: `FileSortOptions`, `FileViewType`, `OpenApkDefaultAction`, `RootBackAction`; редактор закладки `EditBookmarkDirectoryDialogActivity`/`Fragment` (из списка закладок и панели мест); Preference экрана FTP (`PathPreference` и др.).
- Миграции при обновлении версии — `app/AppUpgrader.kt`, по `versionCode`.

## Темы — `ui/theme/`

- **Две фиксированные темы — светлая и тёмная** ([decisions.md](decisions.md), «Две фиксированные темы…»). Палитра — `values/colors_mftlrs.xml` (роли Material 3, `mftlrs_light_*`, `mftlrs_dark_*`), темы — `values/themes_mftlrs.xml`: `Theme.Mftlrs.Material3.Light`, `.Dark`, `.DayNight` (в `values-night/` указывает на `.Dark`). Upstream-тема `Theme.MaterialFiles.Material3` наследует `.DayNight`, просмотрщик картинок (`…Material3.Immersive`) — `.Dark`. Compose — `MftlrsTheme` с той же палитрой ([compose.md](compose.md)).
- Манифест ссылается на `Theme.MaterialFiles.Material3`, `.Material3.Translucent`, `.Material3.Immersive`; подмены темы во время работы нет.
- Светлая или тёмная — по настройке «Ночной режим» (`ui/theme/night/NightModeHelper`): как в системе, выкл., вкл., по времени, при энергосбережении.
- `color_primary_light` / `_dark` (`values/colors.xml`) — палитра mftlrs: ими красятся уведомления. Вторичный текст — `color/m3_*default_color_secondary_text.xml` (на `on_surface_variant`). `colors_google_material3.xml` (нейтральная палитра `m3_ref_palette_*`) нужен библиотеке — не удалять.

## Миниатюры — `coil/`

Coil 2 со своими загрузчиками: `PathAttributesFetcher` (через NIO2, сетевые файлы — по настройке `READ_REMOTE_FILES_FOR_THUMBNAIL`), `VideoFrameFetcher`, `PdfPageFetcher` (`PdfRenderer`), `AppIconFetcher` (иконки APK, appiconloader). Модель — пара `Path` и `BasicFileAttributes` (`path to attributes`), не один `Path`: загрузчики ключатся по ней.

## Отчёты о падениях

- Отчётов пока нет; план — ACRA ([decisions.md](decisions.md), «Отчёты о падениях…»). Места под неё помечены `TODO(mftlrs)`:
  - `app/build.gradle` — зависимости;
  - `app/AppInitializers.kt` — инициализация: ACRA запускают как можно раньше, обычно в `Application.attachBaseContext()`, а класса `Application` нет — решить при подключении;
  - `filelist/ui/page/about/AboutPage.kt` — пункт «Политика конфиденциальности» со ссылкой на `PRIVACY.md`.

## Нативный код и hidden API

- `app/CMakeLists.txt` собирает `libhiddenapi.so` и `libsyscall.so` с `-Wall -Werror`.
- `hiddenapi/HiddenApi.kt` отключает проверки hidden API при старте; аннотация `@RestrictedHiddenApi` помечает рефлексию к скрытым методам. Обёртки над API разных версий Android — `compat/`.

## Хранение данных

- БД нет. SharedPreferences по умолчанию (`Settings`) и отдельный файл для настроек папок (`PathSettings`).
- Пароли серверов — открытым текстом и попадают в резервные копии Android — [bugs.md](bugs.md).

## Ресурсы, переводы, метаданные

- 22 перевода в `res/values-*` (есть `values-ru`); RTL нет: `supportsRtl="false"` ([decisions.md](decisions.md), «Переводы…»). Список языков в настройках (до Android 13) строится из папок `values-*` через `generateLocaleConfig` (`app/build.gradle`), читает его `LocaleConfigCompat`. `app_name` = `mftlrs` — только в `values/strings.xml`, `translatable="false"`.
- Иконка — только адаптивная, `mipmap-anydpi-v26/launcher_icon.xml`: фон — `launcher_icon_color` (`values/colors.xml`, отдельный от темы цвет), белая папка — `mipmap-*/launcher_icon_foreground.png`, монохромный слой — вектор. Иконки ярлыков — тоже адаптивные. Исходники — `art/*.svg` (тот же цвет), PNG переднего слоя и иконки для магазина — `art/generate-png.sh` + `deploy-png.sh` (Inkscape).
- `README.md`, `PRIVACY.md`, `SECURITY.md`, `fastlane/metadata/android/en-US/*.txt` — свои, про mftlrs, с указанием «основано на Material Files». Скриншоты и картинки fastlane — пока upstream.
- Экран «О программе» (`filelist/ui/page/about/`): ссылки — на форк; пункт «Основано на» — на upstream; в «Лицензиях» (`raw/licenses.xml`) первой — запись mftlrs. Правила атрибуции — [decisions.md](decisions.md), заголовки файлов — [style.md](style.md).

## CI

`.github/workflows/android.yml`: на каждый push — `./gradlew assembleDebug lintVitalRelease` на ubuntu с JDK 21, артефакт `app-debug.apk` на 10 дней.
