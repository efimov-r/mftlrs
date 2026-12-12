# Ловушки

На чём легко ошибиться и как правильно. Новые записи — сверху.

## Анимация из `LaunchedEffect` — кадр у цели до начала
- **Что случится:** эффект запускается после кадра, в котором пришли новые данные. Если этот кадр рисует элемент по новым данным («куда» — текущая крошка), а «откуда» и долю 0 задаёт эффект, то один кадр элемент стоит в конечном положении, потом прыгает к началу и едет (полоска крошек дёргалась туда-сюда при входе в папку и «Назад»). То же, если сброс доли (`Animatable.snapTo(0f)`) — в `launch { … }` после смены «откуда». Эффект с ключом `data`, которая приходит заново и без перехода (новые лямбды, проверка ссылок в фоне), перезапускается и обрывает анимацию рывком
- **Как правильно:** «откуда», «куда» и долю хранить в своих состояниях и менять подряд в эффекте, без приостановки (`mutableFloatStateOf`); рисовать по ним, а не по новым данным; саму анимацию — потом, `animate(0f, 1f) { v, _ -> доля = v }`. Ключ эффекта — то, что задаёт переход (ряд и текущая крошка), а не весь объект данных (`FileListBreadcrumbs`). Проверять записью экрана: `adb shell screenrecord`, кадры — `ffmpeg -fps_mode passthrough -vf "crop=…,tile=3x40"` ([testing.md](testing.md))

## Всплывающее окно Compose не заходит под строку состояния
- **Что случится:** `Popup` (подсказка `TooltipBox`, меню), который должен встать над элементом у верхнего края, система сдвигает вниз, ниже строки состояния, — и он ложится на сам элемент. `TooltipAnchorPosition.Above` проверяет только край окна, а окно приложения — под строкой состояния (edge-to-edge)
- **Как правильно:** в своём `PopupPositionProvider` сравнивать с верхним инсетом (`WindowInsets.safeDrawing.getTop`), а не с нулём; не влезает — ставить под элементом (`TooltipPositionProvider` в `ui/compose/MftlrsTooltip.kt`). Инсеты читать в `calculatePosition`, не в композиции

## Копирование на сервер: недописанный файл остаётся
- **Что случится:** ошибка записи не замечена или отмена не убрала недописанное — на сервере остаётся обрезанный файл
- **Как правильно:** поток записи закрывать (`close()`) в успешном пути до `successful = true`: ошибки запросов в полёте всплывают при закрытии (`ForeignCopyMove`, `SftpCopyMove`; SMB → SMB — `awaitPendingWrites()`). Удаление недописанного после отмены — внутри `withInterruptCleared` (`provider/common/InterruptCleared.kt`), иначе оно падает на флаге прерывания; сервер может ещё держать файл (WebDAV «423 Locked») — удаление повторять

## WebDAV: сбой PUT вешает запись
- **Что случится:** после ошибки загрузки запись висит без конца
- **Как правильно:** при сбое отменять `okio.Pipe` (`provider/webdav/client/DavResourceCompat.kt`); оборванная загрузка должна обрывать запрос, а не завершать его как целый

## Срок на весь сетевой запрос чтения рвёт живое чтение
- **Что случится:** на медленной связи копирование падает с «не ответил», хотя данные идут
- **Как правильно:** не ставить срок на весь запрос (`AbstractFileByteChannel`); молчание сервера ловить таймаутом сокета — между ответами

## «Повторить» после ошибки копирования — прогресс больше 100 %
- **Как правильно:** при повторе откатывать счётчик переданного — `rollBackTransferredSize` (`filejob/FileJobs.kt`)

## `remember` в `title()` страницы — только с ключом
- **Что случится:** в шапке заголовок прежней страницы
- **Причина:** заголовок считается в одном месте композиции для всех страниц стека
- **Как правильно:** `remember(ключ страницы)`, например `remember(storageId)`

## Окно главного экрана из другого приложения встаёт поверх открытого mftlrs
- **Что случится:** приложение открывает папку или архив с `FLAG_ACTIVITY_NEW_TASK` (`am start`, `singleInstance`-приложения) — окно с общей `taskAffinity` встаёт в уже открытую задачу mftlrs; «Назад» и «Закрыть» (`finishAndRemoveTask` не у корня закрывает только окно) ведут в прежнее окно mftlrs, а не в вызвавшее приложение
- **Как правильно:** окна из других приложений и ярлыки — `SeparateFileListActivity` с `taskAffinity=""`; выбор файла с ответом и так живёт в задаче вызвавшего. Статические ярлыки в `shortcuts.xml` — с `targetClass`: у MaterialFiles те же действия, и лаунчер без класса показывает выбор приложения

## `Text` без цвета вне `Surface` — чёрный и в тёмной теме
- **Что случится:** текст и значки чёрные на тёмном фоне; в превью не видно — превью обёрнуты в `Surface`
- **Причина:** `Text` и `Icon` без цвета берут `LocalContentColor`, его задаёт только `Surface` (и компоненты M3 на нём), не `MftlrsTheme`; по умолчанию — `Color.Black`
- **Как правильно:** корень каждого `setContent` — внутри `Surface` (у главного экрана — в `FileListRoot`; окна `ui/page/` — свои `Surface`). Цвет у отдельных `Text` ради этого не задавать

## SO_TIMEOUT не ограничивает запись в сокет
- **Что случится:** запись в мёртвое соединение висит минутами, хотя таймаут сокета задан; «Отмена» не помогает — поток стоит в `write`
- **Причина:** `Socket.setSoTimeout` действует только на чтение; у commons-net `dataTimeout` и `defaultTimeout` — это SO_TIMEOUT
- **Как правильно:** запись — частями со сторожем, который по сроку закрывает сокет из другого потока (`provider/common/WriteTimeoutOutputStream`; у FTP — `AbortableFtpClient.cutOff()`); OkHttp делает так сам (`writeTimeout`). `SSLSocket` из другого потока не закрывать — при закрытии он пишет `close_notify` и тоже повиснет; закрывать нижний сокет

## У `FTPClient` уже есть `abort()` — это команда ABOR
- **Что случится:** своё расширение `FTPClient.abort()` молча не вызывается (член класса важнее расширения) — уходит ABOR и ждёт ответа сервера; в наследнике — ошибка компиляции про тип `Boolean`
- **Как правильно:** другое имя — `cutOff()`, `isCutOff` (`provider/ftp/client/AbortableFtpClient.kt`)

## `SocketTimeoutException` — это `InterruptedIOException`: копирование молча исчезает
- **Что случится:** копирование, перенос, извлечение обрываются без окна ошибки, будто их отменили; недописанный файл удалён
- **Причина:** задачи `filejob/` ловят `InterruptedIOException` как отмену пользователем, а `SocketTimeoutException` — его наследник
- **Как правильно:** таймаут — обычный `IOException` с `SocketTimeoutException` в причине: `provider/common/noResponseError()` (так делают `AbstractFileByteChannel`, `WriteTimeoutOutputStream`, FTP — `cutOffOnTimeout`, WebDAV — `NoResponseInterceptor`). «Сервер не ответил» (`ServerConnectionProblem`) ищет его по цепочке причин. Сокетный таймаут библиотеки, всплывающий как есть, даст то же молчание

## `withTimeout` вокруг `runInterruptible` не срабатывает, пока сетевой вызов не сдастся сам
- **Что случится:** обещанный таймаут не наступает: «Узнаём место…» висит минуту и больше, если сервер недоступен
- **Причина:** отмена корутины прерывает поток, но сокет (sshj, smbj, OkHttp) прерыванию не поддаётся, а `runInterruptible` ждёт свой блок до конца
- **Как правильно:** блокирующий сетевой вызов — в корутине вне дерева (`CoroutineScope(Dispatchers.IO).async { … }`), ждать `await()` под `withTimeoutOrNull`; не дождались — `cancel()`, вызов дорабатывает в фоне (`StorageSpaceViewModel.load`). Где таймаут не нужен, а отмена сразу сбрасывает состояние (`ServerConnectionViewModel.cancel`), хватает `runInterruptible`

## sshj: `supportsServerExtension("statvfs@openssh.com", "2")` отвечает «нет» и у OpenSSH
- **Что случится:** место на SFTP-сервере всегда «неизвестно», хотя OpenSSH расширение поддерживает
- **Как правильно:** слать `newExtendedRequest(…)` без проверки; ответ не `EXTENDED_REPLY` (без расширения — `STATUS`) — «не сообщает» (`statvfs` в `provider/sftp/client/Client.kt`)

## Логи приложения на телефоне для проверок в `logcat` не видны
- **Что случится:** на части прошивок `Log.w` и `printStackTrace` mftlrs в `adb logcat` нет — даже с `-s <тег>` и `--pid`; оболочка производителя, похоже, режет логи приложений. На основном телефоне для проверок логи release-сборки видны (`adb logcat -d -s <тег>`)
- **Как правильно:** там, где логов нет, причину искать по поведению (порядок событий, стенд, `curl` к серверу) или временно выводить на экран; R8 логи не вырезает (`proguard-rules.pro` без `assumenosideeffects`)

## SMB после перезапуска сервера: первый запрос по старой сессии молча падает
- **Что случится:** сразу после перезапуска Samba — «Место неизвестно», хотя сервер работает; следующий запрос проходит
- **Причина:** `Client.getSession` (smb) отдаёт сессию из пула, пока `connection.isConnected` — после перезапуска это ещё `true`; `getPathInformation` у корня общей папки глотает `SMBRuntimeException` и отдаёт пустые сведения, соединение не помечается мёртвым
- **Как правильно:** не чинили; «Место неизвестно» без ошибки у SMB — сначала подумать о старой сессии. ↻ на странице хранилища (новое соединение) место получает

## `FTPSClient` по умолчанию принимает почти любой сертификат
- **Что случится:** FTPS работает с подменным сервером — пароль уходит ему
- **Причина:** commons-net по умолчанию проверяет только даты сертификата, без цепочки и имени хоста
- **Как правильно:** каждому `FTPSClient` до `connect()` — `StoreTrustManager` (`provider/ftp/client/CertificateStore.kt`, ставит `Client.createClient`). Новый код с `FTPSClient` — только через него

## mDNS: адреса службы приходят по частям, не все доступны, и Android их кеширует
- **Что случится:** у одного сервера в поиске SMB две строки, одна — с недоступным адресом (NAT виртуальной машины, Docker, VPN); сервер, переставший объявлять себя, ещё около минуты находится
- **Причина:** `NsdManager.ServiceInfoCallback.onServiceUpdated` приходит несколько раз, каждый раз со своим набором адресов (avahi объявляет адреса всех интерфейсов). Android 14+ кеширует mDNS: служба приходит ещё ~1 мин, а имя `.local` уже не разрешается. Лог системы `NsdService: Invalid attribute … Key cannot be empty` — служба без TXT-записи, не mftlrs
- **Как правильно:** обновления одной службы сводить по имени экземпляра и копить адреса; адрес строки — от NetBIOS, потом из подсети телефона, потом любой IPv4 (`mergeLanSmbServers`, `storage/LanSmbServers.kt`). Имя `.local` проверять резолвером в момент находки. Что идёт в системе — `adb shell dumpsys servicediscovery`

## `targetSdk 37` — локальная сеть только с разрешением
- **Что случится:** после перехода на `targetSdk 37` на Android 17+ перестанут работать серверы в домашней сети (SMB, SFTP, FTP, WebDAV по частному адресу), поиск SMB (NetBIOS) и любой свой UDP; TCP падает по таймауту, UDP — с `EPERM`; `.local` не разрешается
- **Причина:** с 37 нужно разрешение `ACCESS_LOCAL_NETWORK` (группа `NEARBY_DEVICES`), [документация Android](https://developer.android.com/privacy-and-security/local-network-permission). Без него можно к адресам из `NsdManager` и DNS на порт 53
- **Как правильно:** пока `targetSdk 36` — ничего не нужно. При переходе на 37 — объяснение и запрос перед первым обращением к локальной сети (как `PermissionRationalePage`), понятная ошибка при отказе; встроенный FTP-сервер на `127.0.0.1` проверить отдельно

## Место в MP4 от ffmpeg Android не видит
- **Что случится:** у видео, которому место записали ffmpeg (`-metadata location=…` в `.mp4`), в «Свойствах» нет «Местоположения»
- **Причина:** ffmpeg в MP4 пишет блок `loci`, а `MediaMetadataRetriever.METADATA_KEY_LOCATION` читает только `©xyz` (строка ISO 6709)
- **Как правильно:** тестовое видео с местом — с `©xyz` в `moov/udta`, как пишет камера Android: размер, `©xyz`, длина строки (2 байта), язык `0x15c7`, строка (`+48.8584+002.2945+035.000/`). Разбор — `iso6709Location` (`fileproperties/FilePropertiesLogic.kt`)

## Кеш Coil отдаёт маленькую картинку для крупного запроса
- **Что случится:** иконка APK в «Свойствах» (96 dp) растянута из иконки списка (40 dp)
- **Причина:** ключ кеша в памяти — путь и дата (`PathAttributesKeyer`), без размера; Coil 2 берёт из кеша картинку меньше запрошенной, если она не помечена как уменьшенная
- **Как правильно:** результат фиксированного размера помечать `isSampled = true` (`AppIconFetcher`); крупные иконки APK — отдельный загрузчик (`PathAttributesFetcher.Factory`). Кадр видео и PDF помечаются по масштабу (`isSampled = scale < 1.0`)

## Отмена файловых вызовов — только прерыванием потока
- **Что случится:** корутину отменили (свернули раздел, сменили папку), а поиск, обход папки или вызов через root идут до конца
- **Причина:** файловые ФС проекта останавливаются по `Thread.interrupted()` (`WalkFileTreeSearchable`, `FutureExtensions` у root, SMB); `withContext(Dispatchers.IO)` поток не прерывает
- **Как правильно:** блокирующий файловый вызов — в `runInterruptible(Dispatchers.IO) { … }` (`Path.observeChanges`, `Path.directoryFiles`, ViewModel «Свойств»); в своих циклах чтения — `ensureActive()` между блоками, в долгом цикле внутри `runInterruptible` — `Thread.interrupted()`. Нативные вызовы (`MediaMetadataRetriever`, `getPackageArchiveInfo`) прерывание не остановит — результат отбрасывать

## `SQLiteDatabase.openDatabase` по умолчанию удаляет «повреждённый» файл
- **Что случится:** «Свойства» чужой базы (`.db`), которую SQLite счёл повреждённой, — файл пользователя удалён, даже открытый только на чтение
- **Причина:** без своего `DatabaseErrorHandler` — `DefaultDatabaseErrorHandler`, он удаляет файл
- **Как правильно:** чужие базы — `OPEN_READONLY` и пустой `DatabaseErrorHandler {}` (`fileproperties/info/DatabaseInfo.kt`); заголовок читать самим, без SQLite

## Плейлист M3U и PLS — MIME `audio/*`, но не звук
- **Что случится:** у `.m3u` в «Свойствах» раздел «Аудио» с ошибкой `setDataSource failed`
- **Как правильно:** проверять не только MIME: у плейлиста раздела «Аудио» нет (`filePropertiesSections` в `FilePropertiesPage.kt`)

## Прокрутка к строке раздела, который раскрывается тем же кадром, — не происходит
- **Что случится:** раздел с текущим раскрыт, а список не прокручен к нему
- **Причина:** эффект прокрутки запускается в том же кадре, что и раскрытие, видит ещё старые строки и снимает флаг «прокрутить»
- **Как правильно:** флаг снимать, только когда строка найдена и прокрутка сделана; не нашлась — ждать следующих строк (`SetPrincipalPage`)
- **Ловушка рядом:** скриншоты mobile-mcp отстают от действий примерно на секунду — перед выводом «нажатие не сработало» снять ещё раз

## Выделенный при открытии текст в поле на `TextFieldState` — окно открывается рывками
- **Что случится:** поле M3 на `TextFieldState` с непустым выделением в фокусе — сразу две ручки выделения, каждая — отдельный `Popup`; пока выезжает панель и клавиатура, окно открывается рывками
- **Причина:** у поля на `TextFieldState` ручки видны при любом непустом выделении, публично их не скрыть; у старого поля на `TextFieldValue` — только после долгого нажатия
- **Как правильно:** поля — только обёртки `ui/compose/MftlrsTextField.kt` (старое поле через переходник, `TextFieldState` вызывающего — источник правды)
- **Ловушка рядом:** у старого поля нет `labelPosition` и `TextObfuscationMode` (пароль — `PasswordVisualTransformation`)

## Тень под полупрозрачной карточкой видна серой рамкой
- **Что случится:** поднятый контекстным меню элемент в первых кадрах подъёма и последних кадрах опускания — серая скруглённая рамка
- **Причина:** Android рисует тень под «непрозрачным» слоем только полосой у края; пока фон полупрозрачный, полоса видна насквозь
- **Как правильно:** тень — только когда фон уже непрозрачен (`liftShadowFraction` в `MftlrsContextMenu.kt`); у любого слоя с `shadowElevation` прозрачность фона и тень менять вместе

## Кнопка M3 без обёртки `Mftlrs*` — без отклика на нажатие
- **Что случится:** новая `IconButton`, `Button`, `DropdownMenuItem`, `SegmentedButton`, `Tab`, FAB или карточка с `onClick` на нажатие не реагирует
- **Причина:** волну выключает `MftlrsTheme`, а `LocalIndication` компоненты M3 не читают
- **Как правильно:** обёртки `ui/compose/MftlrsButtons.kt`, `MftlrsMenuItem`, `MftlrsDropdownMenuItem`; остальное — как в `MftlrsSegmentedRow`, `FileListFab` ([compose.md](compose.md), «Отклик на нажатие»)
- **Ловушка рядом:** `Modifier.indication` с подсветкой поверх кнопки M3 вылезет за неё — место касания выше видимой части (48 dp против 40). Кнопкам с фоном — цвет фона через `mftlrsPressedColor`; поверх — только бледнение `mftlrsPressFade`

## `Icon` с полупрозрачной иконкой — бледнее соседних
- **Что случится:** `Icon` перекрашивает иконку в `LocalContentColor`, но прозрачность заливки оставляет: у `edit_icon`, `open_as_icon` (заливка 54 %) значок светлее соседних
- **Как правильно:** для `Icon` — иконки `*_control_normal_24dp` (белая заливка, `android:tint="?colorControlNormal"`), для карандаша — `edit_icon_control_normal_24dp`; `edit_icon` — для `android:icon` в манифесте

## Android 13+ сам сообщает о копировании в буфер
- **Что случится:** свой тост «Скопировано…» и следом системное превью буфера — два сообщения; системное не отключить
- **Как правильно:** `ClipboardManager.copyText` (`util/ClipboardManagerExtensions.kt`) — свой тост только до Android 13; пароли — `isSensitive = true`. Подсказку о копировании поверх другого приложения (Termux) на 13+ тоже не показывать

## Termux с `PendingIntent` молчит об ошибке
- **Что случится:** `RUN_COMMAND` с `RUN_COMMAND_PENDING_INTENT`, Termux отказал — ни уведомления, ни toast
- **Причина:** если у команды есть ожидающий результат, Termux считает, что ошибку покажет вызывающий (кроме отказа из-за `allow-external-apps`)
- **Как правильно:** любой ответ с `err != Activity.RESULT_OK` показывать самим (`terminal/Termux.kt`). Успех сессии в окне приходит, только когда её закроют, — ждать его нельзя

## Toast длиннее двух строк обрезается
- **Что случится:** на Android 12+ длинный toast обрезается многоточием на второй строке
- **Как правильно:** тексты toast — до ~70 знаков на русском; длинное — в настройки или окно

## `AppOpsManager.OPSTR_MANAGE_EXTERNAL_STORAGE` нет в SDK
- **Что случится:** `Unresolved reference` — константа `@SystemApi`
- **Как правильно:** строка `"android:manage_external_storage"` своей константой (`terminal/Termux.kt`)

## Kotlin-демон падает с `OutOfMemoryError` на трёх сборках сразу
- **Что случится:** `assembleDebug lintVitalRelease :app:testUiTestUnitTest` одной командой — debug, release и uiTest компилируются параллельно, демон Kotlin падает `Java heap space`
- **Как правильно:** `gradlew --stop`, потом `assembleDebug` и отдельно `lintVitalRelease :app:testUiTestUnitTest`

## `rememberSaveable` в странице теряется при смене ширины
- **Что случится:** страница с полем, окно сменило ширину (поворот, DeX) — страница переехала из панели в диалог или обратно, поле пустое
- **Причина:** ключ `rememberSaveable` — путь вызовов в композиции, а у панели (`PageSheet`, слой в окне Activity) и диалога (`PageDialog`, своё окно) путь разный
- **Как правильно:** всё, что должно пережить смену ширины, — `rememberMftlrsPageTextFieldState`, `rememberMftlrsPageState`, `rememberMftlrsPageObject` (`ui/page/MftlrsPageState.kt`) или ViewModel страницы. `rememberSaveable` переживает поворот без смены вида окна, но не переезд

## `ColumnScope` не годится как получатель страницы
- **Что случится:** `open(...)` внутри вложенного `Row` — ошибка `DSL_SCOPE_VIOLATION`
- **Причина:** у `ColumnScope` и `RowScope` DSL-маркер (`@LayoutScopeMarker`)
- **Как правильно:** `MftlrsPageScope` — не `ColumnScope`; нужны `weight` и `align` — свой `Column`

## Root-провайдер и пути, которые не `RootablePath`
- **Что случится:** `callRootable(path1, path2)` (`provider/root/`) бросает `IllegalArgumentException: … is not a RootablePath`, если второй путь — не путь локальной ФС (цель ссылки строкой, `ByteStringPath`). Это не `IOException` — код, ловящий только его, пропускает
- **Как правильно:** для второго пути, который может быть строкой, — `callRootable(path1)` (как в `createSymbolicLink`). Вокруг вызовов провайдера, чья ошибка идёт пользователю, ловить `Exception` (`createSymbolicLinks` в `file/SymbolicLinks.kt`)

## Реальный путь и цель ссылки на локальной ФС
- **Что случится:** `LinuxPath.toRealPath()` бросает `UnsupportedOperationException`; `readSymbolicLink()` локальной ФС возвращает `ByteStringPath`, у которого `root`, `getName`, `resolve` тоже бросают
- **Как правильно:** цель ссылки как путь той же ФС — `resolveSymbolicLinkTarget(строка)` (`file/SymbolicLinks.kt`) или `fileSystem.getPath(readSymbolicLinkByteString().toString())`. Реальный путь — `Path.localRealPathOrNull()` (`provider/linux/LocalLinuxLinks.kt`, `realpath` в своём процессе). Учесть: системные пути — тоже ссылки (`/sdcard`, `/data/user/0`), реальный путь отличается от показанного почти везде

## Тень обрезана во время `fadeIn` / `fadeOut`
- **Что случится:** элемент с тенью (FAB, `Surface` с `shadowElevation`) появляется без тени, в последнем кадре тень возникает рывком
- **Причина:** при alpha < 1 слой `fadeIn`/`fadeOut` рисуется в буфер размером с элемент, тень за его краями обрезается
- **Как правильно:** на элемент с тенью `fadeIn`/`fadeOut` не ставить; прозрачность — `transition.animateFloat` и `graphicsLayer { alpha = …; compositingStrategy = CompositingStrategy.ModulateAlpha }` на самом элементе (`FileListFab`). Тень тогда не гаснет вместе с alpha

## Своя выезжающая панель зависает на полпути, если подхватить её при уходе
- **Что случится:** бросить панель вниз, тут же коснуться и отпустить — панель висит посередине
- **Причина:** бросок уже поставил `visible = false`, касание остановило анимацию ухода, а повторный `onDismissRequest` ничего не меняет
- **Как правильно:** пока `visible = false`, перетаскивание и nested scroll выключены; после отпускания уход доводится до конца (`ui/page/PageSheet.kt`)

## Настройка типа архива хранит имя id из разметки
- **Что случится:** удалили или переименовали `zipRadio`, `tarXzRadio`, `sevenZRadio` — тип архива молча сбрасывается на ZIP или код не собирается
- **Причина:** `Settings.CREATE_ARCHIVE_TYPE` — `ResourceIdSettingLiveData`: хранит имя ресурса и читает через `getIdentifier`
- **Как правильно:** id объявлены в `res/values/ids_mftlrs.xml`, `CreateArchiveType` сопоставляет их с типами. Не трогать, пока настройку не переведут на свои значения (после релиза — с миграцией)

## Нет задачи `testDebugUnitTest`
- **Что случится:** `Task 'testDebugUnitTest' not found`
- **Причина:** AGP 9 создаёт unit-тесты только для `testBuildType`, а он `uiTest`
- **Как правильно:** `.\gradlew.bat :app:testUiTestUnitTest`. Сменить `testBuildType` на `debug` можно — тогда поправить [testing.md](testing.md) и `AGENTS.md`

## `testTagsAsResourceId` действует только на потомков
- **Что случится:** у элемента с `testTag` нет id в дереве accessibility (`mobile_list_elements_on_screen`, `uiautomator dump`)
- **Как правильно:** `semantics { testTagsAsResourceId = true }` — на каждом поддереве со своими `testTag`: корень `FileListScreen`, список в `NavigationPage`; в отдельных окнах и слоях вне `FileListScreen` — внутри них (у окон-страниц ставит `MftlrsPageContainer`)

## `FileItemSet` и `PasteState` меняются на месте
- **Что случится:** выделение или буфер вставки изменились, а Compose или `StateFlow` не перерисовали
- **Причина:** `FileListViewModel` меняет их на месте и публикует тот же объект; `State` и `StateFlow` сравнивают по `equals`
- **Как правильно:** в состояние для Compose класть снимок (копию), а не сам объект

## Неактивная `IconButton` в Compose: тест находит иконку, а не кнопку
- **Что случится:** в дереве accessibility (mobile-mcp, uiautomator) у неактивной кнопки описание висит на отдельном узле иконки с `enabled = true` — поиск по описанию находит «активный» элемент
- **Причина:** у `IconButton(enabled = false)` `contentDescription` у `Icon` не сливается в узел кнопки
- **Как правильно:** описание — на самой кнопке (`Modifier.semantics { contentDescription = … }`), у `Icon` — `null` (`BarIcon` в `FileListTopBar.kt`)

## Compose в debug-сборке лагает — плавность проверять со сборкой R8
- **Что случится:** прокрутка в debug-сборке дёргается — кажется регрессией
- **Причина:** Compose в debuggable-сборке без R8 в разы медленнее (замер на 400 файлах: debug — 7 % рваных кадров, R8 — 0,4 %)
- **Как правильно:** плавность судить только по release: `installRelease` ставит её поверх debug с сохранением данных. Отдельной установке выдать доступ: `adb shell appops set <пакет> MANAGE_EXTERNAL_STORAGE allow`, `adb shell pm grant <пакет> android.permission.POST_NOTIFICATIONS`

## Отступы под системные панели на главном экране
- **Что случится:** последний файл закрыт панелью навигации, отступ двойной или панель заезжает под строку состояния
- **Причина:** слушатель insets на самом `ComposeView` не срабатывает, если в композиции что-то читает insets — отступы нулевые. `WindowInsets.*` Compose на главном экране не проверялись
- **Как правильно:** `FileListActivity` ставит `OnApplyWindowInsetsListener` и флаги `layoutInStatusBar`, `layoutInNavigation` на `android.R.id.content`; отступы `systemBars()` идут параметром `windowInsets` в `FileListRoot` и `FileListScreen`, который раздаёт их частям. В `FileListScreen` и его частях `WindowInsets.*` не использовать

## Клавиатура на главном экране
- **Что случится:** экран уезжает вверх целиком, кнопки под полем под клавиатурой (`adjustPan`); или экран сжимается вместе со списком
- **Причина:** без `windowSoftInputMode` система выбирает `adjustPan`. Высота клавиатуры (`Type.ime()`) уже включает панель навигации. Compat-колбэк анимации insets на старых версиях ставит свой `OnApplyWindowInsetsListener` на View
- **Как правильно:** у `FileListActivity` — `adjustResize`; слушатель на `android.R.id.content` отдаёт клавиатуру отдельно (`imeInset`, px) — только окнам-страницам (панели; диалог берёт её из своего окна) и нижней панели экрана, отступ — `max(панель навигации, клавиатура)`, не сумма. По кадрам — платформенный `WindowInsetsAnimation.Callback`, не compat

## Окно по центру дрожит с клавиатурой — `animateContentSize`
- **Что случится:** окно по центру с полем в фокусе в альбомной ориентации непрерывно дёргается, клавиатура не выезжает; в logcat — `window_animation` каждые ~100 мс
- **Причина:** анимация размера содержимого в окне `Dialog` по размеру содержимого: клавиатура меняет высоту окна, анимация — размер окна, они раскачивают друг друга
- **Как правильно:** анимировать размер содержимого — только в `Dialog` во весь экран (`PageDialog`: окно на весь экран, `Surface` по центру над клавиатурой) и в панели в окне экрана (`PageSheet`). Проверять: окно с полем в фокусе в альбомной ориентации, logcat с фильтром `window_animation` — после открытия записей нет

## Анимация высоты гонится за клавиатурой — `SizeTransform` при нехватке места
- **Что случится:** в альбомной ориентации окно с полем прыгает вверх-вниз, кнопки то видны, то нет; `window_animation` в logcat нет
- **Причина:** `AnimatedContent` с `SizeTransform` анимирует любое изменение размера; высота упирается в место над клавиатурой, которое меняется каждый кадр, и анимация каждый кадр начинается заново
- **Как правильно:** анимировать долю перехода, а не высоту: `ui/page/PageLayout.kt` в каждом кадре меряет страницы по месту и берёт высоту между ними по доле `PageTransition`. Вложенный `verticalScroll` с бесконечной высотой падает. Смотреть по кадрам: `adb exec-out screenrecord --output-format=h264 - > rec.h264` (Git Bash), `ffmpeg -i rec.h264 -vf "mpdecimate,scale=400:-1,tile=6x5" -fps_mode vfr sheet_%02d.png`

## Цвет верхней панели списка файлов не зависит от `colorAppBarSurface`
- **Что случится:** правка `colorAppBarSurface` в теме не меняет панель главного экрана (только экраны на Views)
- **Как правильно:** главный экран на Compose — фон панели и крошек `colorScheme.surfaceContainer` в `filelist/ui/FileListScreen.kt` и `FileListTopBar.kt`

## `gradlew` без `JAVA_HOME`
- **Что случится:** `ERROR: JAVA_HOME is not set and no 'java' command could be found`
- **Как правильно:** подходит JDK из Android Studio: в PowerShell `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"` в той же команде перед `.\gradlew.bat`

## Смена цвета иконки — в нескольких местах
- **Что случится:** иконка в приложении одного цвета, в магазине или в `art/` — другого
- **Причина:** цвет записан в `values/colors.xml` (`launcher_icon_color`), `art/launcher_icon.svg`, 4 SVG ярлыков и `art/generate-png.sh` (фон для магазина)
- **Как правильно:** поменять везде, затем в `art/` запустить `generate-png.sh` и `deploy-png.sh` (bash, Inkscape 1.4 в PATH). Передний слой — `art/launcher_icon_foreground.svg`: при правке формы папки поправить и его. `featureGraphic.png` — сплошная заливка (`magick -size 1024x500 xc:<цвет>`)

## Окно «Добавить на главный экран» — лаунчера, не наше
- **Что случится:** просят поменять кнопки или раскладку окна после «Создать ярлык», а в коде такого окна нет
- **Причина:** `ShortcutManagerCompat.requestPinShortcut` показывает окно лаунчера; без него ярлык не добавить. Ярлык с тем же id лаунчер не обновит
- **Как правильно:** менять своё: окно до него (`CreateShortcutPage`), иконку и название в `ShortcutInfo` (`createShortcutInfo`, `ShortcutIcons.kt`); id ярлыка — новый на каждое создание

## Смена `applicationId` задевает не только `build.gradle`
- **Что случится:** ярлыки в лаунчере не открываются
- **Как правильно:** менять `applicationId` вместе с `android:targetPackage` в `res/xml/shortcuts.xml` (записан строкой). Authority провайдеров и `BuildConfig.APPLICATION_ID` подтянутся сами; `namespace` и пакет Kotlin от него не зависят. Строки действий `me.zhanghai.android.files.intent.action.*` — просто имена

## Настройки хранятся как Parcel — классы моделей менять осторожно
- **Что случится:** после обновления у пользователя молча пропадают серверы с паролями, закладки, стандартные папки, сортировка, папка по умолчанию, домашняя папка FTP-сервера — подставляются значения по умолчанию
- **Причина:** `ParcelValueSettingLiveData` (`settings/SettingLiveDatas.kt`, настройки папок — `settings/PathSettings.kt`) пишет объект через `Parcel.writeValue` → Base64 → строка в SharedPreferences. В байтах — полное имя класса и поля подряд без имён: порядок, типы и состав полей `Storage` и наследников, `BookmarkDirectory`, `StandardDirectorySettings`, `FileSortOptions`, `Path`-классов (с именем класса ФС) — это формат хранения. Переименовали класс, перенесли в другой пакет, изменили поля — старые байты не читаются, `getValue` молча отдаёт значение по умолчанию, следующая запись затирает старое. Формат `Parcel` ещё и не обещан стабильным между версиями Android
- **Как правильно:** до первого релиза — меняем свободно. После — миграция в `app/AppUpgrader.kt` по `versionCode` (прочитать старые байты, записать новые), примеры — удалённый `AppUpgraders.kt` в истории git. Надёжнее перейти на формат с именами полей до релиза — задача в [todo.md](todo.md)

## Импорты NIO — из `java8.nio`, не из `java.nio`
- **Что случится:** код компилируется, но провайдеры не работают или типы не сходятся
- **Как правильно:** бэкенд на бэкпорте `retrofile` — `java8.nio.file.*`, `java8.nio.channels.*`, как в соседних файлах

## Зафиксированные версии библиотек
- **Что случится:** после «обновить всё» ломаются анонимный вход SMB, FTP-сервер, диалог лицензий, полноэкранный просмотр
- **Как правильно:** причины — в комментариях `app/build.gradle`, таблица — [features.md](features.md), «Зафиксированные версии»; обновлять по одной и проверять

## Java-классы в пакетах библиотек
- **Что случится:** после обновления smbj, sshj, dav4jvm или Material сборка падает в `app/src/main/java/{at,com,net}/`
- **Как правильно:** эти классы достают package-private API библиотек — при обновлении такой библиотеки проверять её класс

## Release без ключа подписывается debug-ключом
- **Что случится:** release-APK ставится, но подписан debug-ключом — публиковать нельзя
- **Причина:** `signing.gradle` берёт `signing.properties`, затем переменные `STORE_FILE`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; не нашёл `storeFile` — `release` берёт `signingConfigs.debug`, чтобы локальный release ставился поверх debug
- **Как правильно:** для публикации — `signing.properties` и `signing.jks` в корне (в `.gitignore`; в git и документацию не класть), проверить подпись (`apksigner verify --print-certs`)

## Вызовы локальной ФС могут уйти в root-процесс
- **Что случится:** операция неожиданно идёт через root-процесс или падает по таймауту 15 с
- **Причина:** `LinuxFileSystemProvider` — `RootableFileSystemProvider`: при `ROOT_STRATEGY = AUTOMATIC` вызов уходит в root-процесс (Shizuku, без него — `su`), если путь «требует root»
- **Как правильно:** отлаживая доступ к файлам, сначала смотреть настройку стратегии root и `provider/root/RootablePath.kt`
