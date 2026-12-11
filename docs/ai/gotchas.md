# Ловушки

На чём легко ошибиться и как правильно. Новые записи — сверху.

## Окно главного экрана из другого приложения встаёт поверх открытого mftlrs
- **Что случится:** другое приложение открывает папку или архив с `FLAG_ACTIVITY_NEW_TASK` (так делают `am start`, `singleInstance`-приложения вроде Amaze) — окно с общей `taskAffinity` встаёт третьим в уже открытую задачу mftlrs; «Назад» и «Закрыть» (`finishAndRemoveTask` не у корня задачи закрывает только окно) возвращают в прежнее окно mftlrs, а не в вызвавшее приложение (проверено на телефоне 2026-12-11)
- **Как правильно:** окна из других приложений и ярлыки — `SeparateFileListActivity` с `taskAffinity=""`; выбор файла с ответом и так живёт в задаче вызвавшего (с `NEW_TASK` система сразу отменяет ответ). Статические ярлыки в `shortcuts.xml` — с `targetClass`: у MaterialFiles те же действия (`VIEW_DOWNLOADS`, `MANAGE_FTP_SERVER`), и лаунчер XOS без класса показывает выбор приложения. Лаунчер XOS в «Недавних» заголовков карточек не показывает — `setTaskDescription` на нём не проверить

## `Text` без цвета вне `Surface` — чёрный и в тёмной теме
- **Что случится:** имена файлов в списке и сетке и текст пустой папки на главном экране были чёрными на тёмном фоне (найдено владельцем 2026-12-11). В превью этого не видно: превью обёрнуты в `Surface`
- **Причина:** `Text` и `Icon` без явного цвета берут `LocalContentColor`, а его задаёт только `Surface` (и компоненты M3 на нём). `MftlrsTheme` его не задаёт, вне `Surface` остаётся значение Compose по умолчанию — `Color.Black`
- **Как правильно:** корень каждого `setContent` — внутри `Surface`: у главного экрана — `Surface(color = colorScheme.background)` в `FileListRoot`; окна и панели (`ui/page/`) — свои `Surface`. Цвет у отдельных `Text` ради этого не задавать

## SO_TIMEOUT не ограничивает запись в сокет
- **Что случится:** запись в мёртвое соединение висит минутами (пока не сдастся TCP), хотя таймаут сокета задан; «Отмена» не помогает — поток стоит в `write`
- **Причина:** найдено 2026-12-10 на FTP (запись висела весь обрыв): `Socket.setSoTimeout` действует только на чтение. У commons-net `dataTimeout` и `defaultTimeout` — это SO_TIMEOUT
- **Как правильно:** запись — частями со сторожем, который по сроку закрывает сокет из другого потока (`provider/common/WriteTimeoutOutputStream`; у FTP сокеты закрывает `AbortableFtpClient.cutOff()`); OkHttp делает так сам (`writeTimeout`, `AsyncTimeout`). Закрывать сам поток `SSLSocket` из другого потока нельзя: при закрытии он пишет `close_notify` и тоже повиснет — закрывать нижний сокет

## У `FTPClient` уже есть `abort()` — это команда ABOR
- **Что случится:** своё расширение `FTPClient.abort()` молча не вызывается: член класса важнее расширения, вместо обрыва соединения уходит ABOR и ждёт ответа сервера; при переопределении в наследнике — ошибка компиляции «Return type … is not a subtype of … Boolean»
- **Причина:** найдено 2026-12-11 при правке таймаутов FTP
- **Как правильно:** другое имя — `cutOff()`, `isCutOff` (`ftp/client/AbortableFtpClient.kt`)

## `SocketTimeoutException` — это `InterruptedIOException`: копирование молча исчезает
- **Что случится:** операция с файлами (копирование, перенос, извлечение) обрывается без окна ошибки и без уведомления — будто её отменили; недописанный файл удалён
- **Причина:** найдено 2026-12-09 на стенде с таймаутом чтения SMB: `SocketTimeoutException` наследует `InterruptedIOException`, а задачи в `filejob/` ловят `InterruptedIOException` как отмену пользователем (`FileJob.run` — только `printStackTrace`, без toast)
- **Как правильно:** таймаут — обычный `IOException` с `SocketTimeoutException` в причине: `provider/common/noResponseError()` (так делают `AbstractFileByteChannel`, `WriteTimeoutOutputStream`, FTP — `cutOffOnTimeout`, WebDAV — `NoResponseInterceptor`): окно ошибки с «Повторить», а распознавание «Сервер не ответил» (`ServerConnectionProblem`) ищет его по цепочке причин. Сокетный таймаут библиотеки, всплывающий как есть, даст то же молчание — так было у WebDAV и FTP до 2026-12-11 ([bugs.md](bugs.md), «Решённые»)

## `withTimeout` вокруг `runInterruptible` не срабатывает, пока сетевой вызов не сдастся сам
- **Что случится:** обещанный таймаут (место на странице хранилища — 10 с) не наступает: «Узнаём место…» висит минуту и больше, если сервер недоступен
- **Причина:** найдено 2026-12-06 на телефоне. Отмена корутины прерывает поток (`Thread.interrupt`), но соединение по сокету (sshj, smbj, OkHttp) прерыванию не поддаётся, а `withContext` внутри `runInterruptible` ждёт свой блок до конца — таймаут сработает, лишь когда соединение само упадёт по своему таймауту
- **Как правильно:** блокирующий сетевой вызов — в отдельной корутине вне дерева (`CoroutineScope(Dispatchers.IO).async { … }`), ждать только `await()` под `withTimeoutOrNull`; не дождались — `cancel()`, вызов дорабатывает в фоне (`StorageSpaceViewModel.load`). Где таймаут не нужен, а отмена сразу сбрасывает состояние (`ServerConnectionViewModel.cancel`), хватает и `runInterruptible`

## sshj: `supportsServerExtension("statvfs@openssh.com", "2")` отвечает «нет» и у OpenSSH
- **Что случится:** место на SFTP-сервере всегда «неизвестно», хотя сервер (OpenSSH) расширение поддерживает; а если засекать «запрос», которого не было, — «1 мс» в строке ответа
- **Причина:** найдено 2026-12-06 на стенде (sshj 0.40, OpenSSH на Manjaro): проверка поддержки в sshj вернула `false`, тот же запрос без проверки — ответ `EXTENDED_REPLY` с местом. Почему — не разбирали (по памяти: sshj сверяет данные расширения строкой)
- **Как правильно:** слать `newExtendedRequest(…)` без проверки, ответ не `EXTENDED_REPLY` (у сервера без расширения — `STATUS`) — «не сообщает» (`statvfs` в `provider/sftp/client/Client.kt`)

## Логи приложения на телефоне для проверок в `logcat` не видны
- **Что случится:** `Log.w` и `printStackTrace` mftlrs в `adb logcat` отсутствуют — даже `-s <тег>` и `--pid` пусты, ошибку по логу не найти
- **Причина:** проверено 2026-12-06 на телефоне агента (Android 15, оболочка производителя): от процесса приложения в `logcat` только системные строки. Похоже, оболочка режет логи приложений — не разбирали. На основном телефоне для проверок (Android 17) `Log.w` release-сборки виден (`adb logcat -d -s <тег>`, 2026-12-11)
- **Как правильно:** причину искать по поведению (порядок событий, стенд, `curl` к серверу) или временно выводить её на экран; R8 логи не вырезает (`proguard-rules.pro` без `assumenosideeffects`)

## SMB после перезапуска сервера: первый запрос по старой сессии молча падает
- **Что случится:** сразу после перезапуска Samba страница хранилища показывает «Место неизвестно», хотя сервер работает; список папки на главном экране после этого открывается, и следующий запрос места проходит
- **Причина:** `Client.getSession` (smb, upstream) отдаёт сессию из пула, пока `connection.isConnected` — после перезапуска сервера это ещё `true`; `getPathInformation` у корня общей папки ловит `SMBRuntimeException` сведений о ресурсе и отдаёт их пустыми — ошибка не всплывает, соединение не помечается мёртвым (проверено 2026-12-06 на стенде)
- **Как правильно:** не чинили; «Место неизвестно» без ошибки у SMB — сначала подумать о старой сессии. ↻ на странице хранилища (новое соединение) место получает

## `FTPSClient` по умолчанию принимает почти любой сертификат
- **Что случится:** FTPS работает с подменным сервером — канал шифруется, но с кем, не проверяется; пароль уходит подменному
- **Причина:** commons-net (`FTPSClient`, 3.13) по умолчанию ставит `TrustManagerUtils.getValidateServerCertificateTrustManager()` — он проверяет только даты сертификата, без цепочки; имя хоста по умолчанию не проверяется (`setHostnameVerifier`, `setEndpointCheckingEnabled` выключены). Так было в upstream до 2026-12-06
- **Как правильно:** каждому `FTPSClient` — свой `TrustManager` до `connect()`: в mftlrs это `StoreTrustManager` (`provider/ftp/client/CertificateStore.kt`, ставит `Client.createClient`). Новый код с `FTPSClient` — только через него

## mDNS: адреса службы приходят по частям, не все доступны, и Android их кеширует
- **Что случится:** у одного сервера в поиске SMB две строки, одна — с адресом, до которого с телефона не достать (`10.0.2.15`); сервер, который перестал объявлять себя, ещё около минуты находится
- **Причина:** проверено 2026-12-05 на телефоне (Android 15) со стендом [testing.md](testing.md), «Стенд поиска SMB». `NsdManager.ServiceInfoCallback.onServiceUpdated` приходит несколько раз, и каждый раз со своим набором адресов: сначала адрес NAT виртуальной машины и IPv6, потом адрес моста, потом только IPv6 — avahi объявляет адреса всех интерфейсов (так же у NAS с Docker или VPN). Android 14+ ведёт свой кеш mDNS (`MdnsDiscoveryManager`): после остановки avahi служба приходила ещё ~1 мин, имя `.local` при этом уже не разрешалось (`send_mdns: timeout`). Ещё: служба без TXT-записи даёт в логе системы `NsdService: Invalid attribute … Key cannot be empty` — это система, не mftlrs
- **Как правильно:** обновления одной службы сводить по имени экземпляра и копить адреса; адрес строки — тот, что нашёл NetBIOS, потом из подсети телефона, потом любой IPv4 (`mergeLanSmbServers`, `storage/LanSmbServers.kt`). Имя `.local` проверять резолвером в момент находки — в кеше оно может быть уже мёртвым. Что идёт в системе — `adb shell dumpsys servicediscovery`: активные запросы по uid и журнал событий с адресами

## `targetSdk 37` — локальная сеть только с разрешением
- **Что случится:** после перехода на `targetSdk 37` (Android 17) на Android 17+ перестанут работать серверы в домашней сети (SMB, SFTP, FTP, WebDAV по частному адресу), поиск SMB (опрос NetBIOS) и любой свой UDP по локальной сети; TCP обычно падает по таймауту, UDP — с `EPERM`. Имена `.local` тоже не разрешатся
- **Причина:** защита локальной сети ([документация Android](https://developer.android.com/privacy-and-security/local-network-permission), прочитано агентом 2026-12-05): при `targetSdk` 36 и ниже доступ даёт `INTERNET` неявно, с 37 — нужно разрешение `ACCESS_LOCAL_NETWORK`, запрашиваемое у пользователя (группа `NEARBY_DEVICES`: кто уже дал Bluetooth или «Устройства поблизости» — повторно не спросят). Касается TCP (подключение и приём) и UDP — unicast, multicast, broadcast, отправки и приёма. Без разрешения можно подключаться к адресам, полученным через `NsdManager` (`resolveService`, `registerServiceInfoCallback`), и DNS на порт 53
- **Как правильно:** сейчас `targetSdk 36` — менять ничего не нужно, разрешение не запрашивать. При переходе на 37 — объяснение и запрос перед первым обращением к локальной сети (по образцу `PermissionRationalePage`), понятная ошибка при отказе вместо таймаута; встроенный FTP-сервер на `127.0.0.1` проверить отдельно

## Место в MP4 от ffmpeg Android не видит
- **Что случится:** у видео, которому место записали через ffmpeg (`-metadata location=…` в `.mp4`), в «Свойствах» нет «Местоположения», хотя ffprobe его показывает
- **Причина:** ffmpeg в MP4 пишет место блоком `loci` (3GPP: широта и долгота числами), а `©xyz` (строка ISO 6709) — только в MOV; `MediaMetadataRetriever.METADATA_KEY_LOCATION` берёт место из `©xyz`, `loci` не читает. Проверено 2026-12-04 на телефоне (Android 15): тот же файл с добавленным `©xyz` место показывает, с `©xyz` вида `+48.8584+002.2945+035.000/` — и высоту
- **Как правильно:** тестовое видео с местом делать с `©xyz` в `moov/udta`, как пишет камера Android (`MediaRecorder`): размер, `©xyz`, длина строки (2 байта), язык `0x15c7`, строка. Строку разбирает `iso6709Location` (`fileproperties/FilePropertiesLogic.kt`): градусы, необязательная высота, после неё может быть `CRS…`

## Кеш Coil отдаёт маленькую картинку для крупного запроса
- **Что случится:** иконка APK в «Свойствах» (96 dp) растянута из иконки списка (40 dp), если список уже её загрузил
- **Причина:** ключ кеша в памяти — путь и дата (`PathAttributesKeyer`), размера в нём нет; Coil 2 берёт из кеша картинку меньше запрошенной, если она не помечена как уменьшенная (`isSampled = false`). Так было у `AppIconFetcher`: иконка рисуется в одном размере загрузчика. Поведение кеша — по памяти об исходниках Coil 2 (`MemoryCacheService.isSizeValid`), отдельно не проверялось; с пометкой иконка на телефоне чёткая
- **Как правильно:** результат фиксированного размера помечать `isSampled = true` (`AppIconFetcher`, 2026-12-04) — тогда для крупного запроса Coil загрузит заново; для крупных иконок APK — отдельный загрузчик (`PathAttributesFetcher.Factory`, больше 40 dp — 96 dp). Кадр видео и PDF уже помечаются по масштабу (`isSampled = scale < 1.0`)

## Отмена файловых вызовов — только прерыванием потока
- **Что случится:** корутину с чтением файла отменили (свернули раздел, сменили папку), а поиск, обход папки или вызов через root идут дальше до конца
- **Причина:** файловые ФС проекта останавливаются по `Thread.interrupted()` (`WalkFileTreeSearchable`, `FutureExtensions` у root, SMB) — раньше их прерывал `future.cancel(true)`. Отмена корутины поток не прерывает: `withContext(Dispatchers.IO) { … }` доработает блокирующий вызов
- **Как правильно:** блокирующий файловый вызов — в `runInterruptible(Dispatchers.IO) { … }` (`FilePropertiesLoadViewModel`, `FilePropertiesFileViewModel`, `SetPrincipalViewModel`, `Path.observeChanges`, `Path.directoryFiles`, `Path.searchFiles`); в своих циклах чтения — ещё и `ensureActive()` между блоками (суммы, `info/`), а в долгом цикле внутри `runInterruptible` — `Thread.interrupted()` (`readPrincipals`: подписи приложений). Нативные вызовы (`MediaMetadataRetriever`, `getPackageArchiveInfo`) прерывание не остановит, но результат отброшен и следующие шаги не выполняются

## `SQLiteDatabase.openDatabase` по умолчанию удаляет «повреждённый» файл
- **Что случится:** «Свойства» чужой базы (`.db`), которую SQLite счёл повреждённой, — файл пользователя удалён
- **Причина:** без своего `DatabaseErrorHandler` Android берёт `DefaultDatabaseErrorHandler`, а он при ошибке «database disk image is malformed» удаляет файл базы, даже открытой только на чтение
- **Как правильно:** чужие базы открывать с `OPEN_READONLY` и пустым обработчиком `DatabaseErrorHandler {}` (`fileproperties/info/DatabaseInfo.kt`); заголовок (формат, страница, кодировка, `user_version`) читать самим, без SQLite

## Плейлист M3U и PLS — MIME `audio/*`, но не звук
- **Что случится:** у `.m3u` в «Свойствах» раздел «Аудио» с ошибкой `setDataSource failed` (найдено агентом 2026-12-03)
- **Причина:** `audio/x-mpegurl`, `audio/x-scpls` проходят `isAudio`, а `MediaMetadataRetriever` плейлист не читает
- **Как правильно:** проверять не только MIME: раздел «Аудио» не показывается, если формат — плейлист (`filePropertiesSections` в `FilePropertiesPage.kt`)

## Прокрутка к строке раздела, который раскрывается тем же кадром, — не происходит
- **Что случится:** «Изменить владельца» — раздел с текущим раскрыт, а список не прокручен к нему (найдено агентом 2026-12-02)
- **Причина:** первый `LaunchedEffect` ставит раскрытые разделы, второй (прокрутка, ключ — строки списка) запускается в том же кадре и видит ещё старые строки — без строк раздела; не нашёл строку — снял флаг «прокрутить», и следующий запуск уже ничего не делает
- **Как правильно:** флаг снимать только когда строка найдена и прокрутка сделана; не нашлась — выйти и ждать следующих строк (`SetPrincipalPage`)
- **Ловушка рядом:** скриншоты mobile-mcp отстают от действий примерно на секунду — анимация, снятая сразу после нажатия, выглядит как пропавшее нажатие; перед выводом снимать ещё раз

## Выделенный при открытии текст в поле на `TextFieldState` — окно открывается рывками
- **Что случится:** поле `OutlinedTextField(state = …)` / `BasicTextField(state = …)` с непустым выделением (`TextFieldState(text, TextRange(0, n))`) в фокусе — сразу две ручки выделения, каждая — отдельное окно (`Popup`). Пока выезжает панель и поднимается клавиатура, их создание и раскладка занимают UI-поток: «Переименовать» — 37% рваных кадров, 90-й перцентиль ~100 мс (найдено 2026-12-01, [bugs.md](bugs.md))
- **Причина:** у поля на `TextFieldState` ручки видны при любом непустом выделении, касание не проверяется; скрыть их публично нельзя. У старого поля на `TextFieldValue` ручки — только после долгого нажатия или перетаскивания
- **Как правильно:** поля — только обёртки `MftlrsTextField`, `MftlrsPasswordField`, `MftlrsBareTextField` (`ui/compose/MftlrsTextField.kt`): внутри старое поле (`value` / `onValueChange`) через приватный переходник `TextFieldStateValue`, `TextFieldState` вызывающего остаётся источником правды
- **Ловушка рядом:** у старого поля нет `labelPosition` (подпись всегда над рамкой) и `TextObfuscationMode` (пароль — `PasswordVisualTransformation`, последний символ не показывается)

## Тень под полупрозрачной карточкой видна серой рамкой
- **Что случится:** поднятый контекстным меню элемент в первом кадре подъёма и в последних кадрах опускания — серая скруглённая рамка со светлым прямоугольником внутри (найдено владельцем 2026-12-01 на верхней строке списка; по кадрам записи экрана)
- **Причина:** у карточки поднятого (`ContextMenuOverlay` в `ui/compose/MftlrsContextMenu.kt`) фон проявляется быстрее подъёма (`CARD_FADE_FACTOR`), а тень (`shadowElevation`) была с начала подъёма. Android рисует тень под непрозрачным, по его мнению, слоем только полосой у края — пока фон карточки полупрозрачный, полоса видна насквозь. Подсветка нажатия ни при чём: с красной подсветкой рамка осталась серой, без тени — пропала
- **Как правильно:** тень — только когда фон слоя уже непрозрачен (`liftShadowFraction`); у любого слоя с `shadowElevation` прозрачность фона и тень менять вместе

## Кнопка M3 без обёртки `Mftlrs*` — без отклика на нажатие
- **Что случится:** новая `IconButton`, `Button`, `DropdownMenuItem`, `SegmentedButton`, `Tab`, `FloatingActionButton` или карточка с `onClick` на нажатие никак не реагирует (найдено при замене волны, 2026-12-01)
- **Причина:** волну (ripple) M3 выключает `MftlrsTheme` (`LocalRippleConfiguration provides null`), а `LocalIndication` компоненты M3 не читают — свой отклик им дают только обёртки. `clickable`, `toggleable`, `selectable` без своей `indication` берут подсветку из `LocalIndication` сами
- **Как правильно:** кнопки — `MftlrsButton`, `MftlrsFilledTonalButton`, `MftlrsOutlinedButton`, `MftlrsIconButton`, `MftlrsIconToggleButton` (`ui/compose/MftlrsButtons.kt`), пункты меню — `MftlrsMenuItem` и `MftlrsDropdownMenuItem`; остальное — как в `MftlrsSegmentedRow`, `FileListFab`, `CopyPathPage` ([compose.md](compose.md), «Отклик на нажатие»)
- **Ловушка рядом:** подсветку по форме нельзя рисовать `Modifier.indication` поверх кнопки M3 — у неё место для касания выше видимой части (`minimumInteractiveComponentSize`: 48 dp против 40), подсветка вылезет на 4 dp сверху и снизу. Кнопкам с фоном — цвет фона через `mftlrsPressedColor`; `Modifier.indication` поверх — только бледнение (`mftlrsPressFade`, размер не важен) и строки без запаса (`DropdownMenuItem`)

## `Icon` с полупрозрачной иконкой — бледнее соседних
- **Что случится:** `Icon(painterResource(...))` перекрашивает иконку в `LocalContentColor`, но прозрачность заливки оставляет. У `edit_icon` и `open_as_icon` заливка — `activity_icon_tint` (вторичный текст, 54 %): карандаш в ряду меню файла был светлее остальных (найдено 2026-11-30 владельцем)
- **Как правильно:** для `Icon` — иконки `*_control_normal_24dp`: белая заливка и `android:tint="?colorControlNormal"`; для карандаша — `edit_icon_control_normal_24dp`. `edit_icon` оставлен для `android:icon` в манифесте

## Android 13+ сам сообщает о копировании в буфер
- **Что случится:** свой тост «Скопировано…» после `setPrimaryClip` — и следом системное превью буфера: два сообщения подряд (найдено 2026-11-28 на телефоне). Отключить системное нельзя
- **Как правильно:** копировать через `ClipboardManager.copyText` (`util/ClipboardManagerExtensions.kt`) — свой тост только при `SDK_INT < TIRAMISU`; пароли — с `isSensitive = true` (`ClipDescription.EXTRA_IS_SENSITIVE`: в превью системы — точки). Подсказку о копировании поверх другого приложения (Termux) на 13+ тоже не показывать

## Termux с `PendingIntent` молчит об ошибке
- **Что случится:** `RUN_COMMAND` с `RUN_COMMAND_PENDING_INTENT`, Termux отказал (папка ему недоступна, нет пути) — своего уведомления и toast Termux не показывает, пользователь ничего не видит (найдено 2026-11-28 на телефоне)
- **Причина:** `TermuxPluginUtils.processPluginExecutionCommandError`: если у команды есть ожидающий результат, уведомление не нужно — «вызывающий обработает результат». Исключение — отказ из-за `allow-external-apps`: о нём Termux уведомляет всегда
- **Как правильно:** любой ответ с `err != Activity.RESULT_OK` показывать самим (`terminal/Termux.kt`, `ResultReceiver`). Успех сессии в окне приходит, только когда её закроют, — ждать его нельзя

## Toast длиннее двух строк обрезается
- **Что случится:** длинная подсказка в toast (Android 12+) обрезается многоточием на второй строке — конец («Настройки → Рекомендации») не виден (найдено 2026-11-28 на телефоне, 720 px)
- **Как правильно:** тексты toast — до ~70 знаков на русском; длинное — в настройки или в окно

## `AppOpsManager.OPSTR_MANAGE_EXTERNAL_STORAGE` нет в SDK
- **Что случится:** `Unresolved reference 'OPSTR_MANAGE_EXTERNAL_STORAGE'` — константа помечена `@SystemApi`
- **Как правильно:** строка `"android:manage_external_storage"` своей константой (`terminal/Termux.kt`)

## Kotlin-демон падает с `OutOfMemoryError` на трёх сборках сразу
- **Что случится:** `assembleDebug lintVitalRelease :app:testUiTestUnitTest` одной командой — компиляция debug, release и uiTest идёт параллельно, демон Kotlin падает `Java heap space` (2026-11-28)
- **Как правильно:** `gradlew --stop`, потом `assembleDebug` отдельно и `lintVitalRelease :app:testUiTestUnitTest` отдельно

## `rememberSaveable` в странице теряется при смене ширины
- **Что случится:** открыта страница окна с полем («+» → «Новая папка»), окно сменило ширину (поворот, складной, DeX) — страница переехала из панели снизу в диалог или обратно, а поле пустое; вернулись к прежней ширине — в поле старый текст (найдено 2026-11-27 на телефоне)
- **Причина:** ключ значения `rememberSaveable` — хеш пути вызовов в композиции. У панели (`PageSheet`, слой в окне Activity) и диалога (`PageDialog`, своё окно `Dialog`) путь до страницы разный: `SaveableStateHolder` записи сохраняет значения, но в другом контейнере их не находит (и бережёт непрочитанные до возврата)
- **Как правильно:** поля, флажки и всё, что должно пережить смену ширины, — `rememberMftlrsPageTextFieldState`, `rememberMftlrsPageState`, `rememberMftlrsPageObject` (`ui/page/MftlrsPageState.kt`, ключ — имя поля) или ViewModel страницы: всё это лежит в хранилище ViewModel записи. `rememberSaveable` в странице переживает «Назад» на неё и поворот без смены вида окна, но не переезд. Решение владельца (2026-11-27) — поля во ViewModel; отказались: от одного контейнера-слоя в окне Activity для панели и диалога

## `ColumnScope` не годится как получатель страницы
- **Что случится:** `open(...)` страницы внутри вложенного `Row` — ошибка компиляции `DSL_SCOPE_VIOLATION`: «cannot be called in this context with an implicit receiver»
- **Причина:** у `ColumnScope` и `RowScope` DSL-маркер (`@LayoutScopeMarker`); если `MftlrsPageScope` наследует `ColumnScope`, внутри `Row` его методы без явного получателя не вызвать (найдено 2026-11-27)
- **Как правильно:** `MftlrsPageScope` — не `ColumnScope`; страница стоит в `Column` контейнера, но `weight` и `align` ей недоступны — нужны, свой `Column`

## Root-провайдер и пути, которые не `RootablePath`
- **Что случится:** `callRootable(path1, path2)` (`provider/root/RootablePath.kt`) бросает `IllegalArgumentException: … is not a RootablePath`, если второй путь — не путь локальной ФС, например цель ссылки строкой (`ByteStringPath`). Это не `IOException`: код, который ловит только `IOException`, пропускает её; `FileJob` показывает тост с сырым текстом (обнаружено 2026-11-25, ссылки не создавались вообще)
- **Как правильно:** в `RootableFileSystemProvider` для второго пути, который может быть строкой, — `callRootable(path1)` по первому пути (так сделано в `createSymbolicLink`). Вокруг вызовов провайдера, которые показывают ошибку пользователю, ловить `Exception`, а не только `IOException` (`createSymbolicLinks` в `file/SymbolicLinks.kt`, «Изменить цель»)

## Реальный путь и цель ссылки на локальной ФС
- **Что случится:** `LinuxPath.toRealPath()` бросает `UnsupportedOperationException`; `readSymbolicLink()` локальной ФС возвращает `ByteStringPath`, у которого `root`, `getName`, `resolve` тоже бросают `UnsupportedOperationException` (обнаружено 2026-11-25)
- **Как правильно:** цель ссылки как путь той же ФС — `fileSystem.getPath(readSymbolicLinkByteString().toString())` или `resolveSymbolicLinkTarget(строка)` (`file/SymbolicLinks.kt`). Реальный путь — только свой обход по компонентам через провайдер (был `readRealPath`, удалён вместе с окном «путь / реальный путь», [decisions.md](decisions.md), «Симлинки»). Учесть: в пространстве монтирования приложения системные пути — тоже ссылки (`/sdcard`, `/data/user/0` → `/data/data`), реальный путь отличается от показанного почти везде

## Тень обрезана во время `fadeIn` / `fadeOut`
- **Что случится:** элемент с тенью (FAB, `Surface` с `shadowElevation`) плавно появляется без тени, а в последнем кадре тень возникает рывком
- **Причина:** `fadeIn`/`fadeOut` у `AnimatedVisibility` задают alpha через `graphicsLayer` обёртки; при alpha < 1 слой рисуется в offscreen-буфер размером с элемент, а тень ребёнка лежит за его краями и обрезается. При alpha = 1 буфер выключается, тень появляется целиком (FAB главного экрана, 2026-11-22)
- **Как правильно:** не ставить `fadeIn`/`fadeOut` на элемент с тенью. Прозрачность — `transition.animateFloat` внутри `AnimatedVisibility` и `graphicsLayer { alpha = …; compositingStrategy = CompositingStrategy.ModulateAlpha }` на самом элементе: без буфера тень не обрезается, но и не гаснет вместе с alpha — в начале появления видна тень почти прозрачной кнопки. Так сделано в `FileListFab`. Не сработало: тень своим `graphicsLayer { shadowElevation; shape }` с обнулённой тенью FAB — на телефоне тени не было совсем, причина не выяснена (2026-11-22)

## Своя выезжающая панель зависает на полпути, если подхватить её при уходе
- **Что случится:** бросить панель вниз, тут же коснуться её и отпустить — панель висит в среднем положении (или возвращается открытой, хотя экран считает её закрытой)
- **Причина:** бросок уже вызвал `onDismissRequest` → `visible = false` → анимация ухода; касание с небольшим сдвигом начинает перетаскивание и останавливает её, а повторный `onDismissRequest` после отпускания ничего не меняет — `visible` уже `false`, `LaunchedEffect(visible)` не перезапускается (обнаружено 2026-11-21)
- **Как правильно:** пока `visible = false`, перетаскивание и nested scroll панели выключены; решение после отпускания при `visible = false` само доводит уход до конца (`ui/page/PageSheet.kt`)

## Настройка типа архива хранит имя id из разметки
- **Что случится:** после удаления `zipRadio`, `tarXzRadio`, `sevenZRadio` выбранный тип архива молча сбрасывается на ZIP или не собирается код
- **Причина:** `Settings.CREATE_ARCHIVE_TYPE` — `ResourceIdSettingLiveData`: хранит имя ресурса (`"tarXzRadio"`) и читает через `getIdentifier`. Это были id `RadioButton` удалённой `create_archive_dialog.xml` (2026-11-20)
- **Как правильно:** id объявлены в `res/values/ids_mftlrs.xml`, `CreateArchiveType` сопоставляет их с типами. Не удалять и не переименовывать, пока настройку не переведут на свои значения (после первого релиза — с миграцией в `app/AppUpgrader.kt`)

## Нет задачи `testDebugUnitTest`
- **Что случится:** `gradlew testDebugUnitTest` — `Task 'testDebugUnitTest' not found`
- **Причина:** AGP 9 создаёт unit-тесты только для `testBuildType`, а он у нас `uiTest` (остался от удалённых UI-тестов) (обнаружено 2026-11-20)
- **Как правильно:** запускать `.\gradlew.bat :app:testUiTestUnitTest`. Сменить `testBuildType` на `debug` можно — задача станет `testDebugUnitTest`, поправить [testing.md](testing.md) и `AGENTS.md`

## `testTagsAsResourceId` действует только на потомков
- **Что случится:** у элемента с `testTag` нет id в дереве accessibility (`mobile_list_elements_on_screen`, `uiautomator dump`)
- **Причина:** `semantics { testTagsAsResourceId = true }` превращает `testTag` в id только внутри своего поддерева. Боковая панель `FileListNavigation` лежала снаружи `FileListScreen`, у которого флаг стоял на корне (обнаружено 2026-11-20)
- **Как правильно:** флаг — на каждом поддереве со своими `testTag`: корень `FileListScreen` и список мест в `NavigationPage`. Элементы в своём окне (диалоги) и слои поверх экрана вне `FileListScreen` (`PageSheet`) — флаг ставить внутри них; у окон-страниц его ставит `MftlrsPageContainer`

## `FileItemSet` и `PasteState` меняются на месте
- **Что случится:** выделение или буфер вставки изменились, а Compose или `StateFlow` не перерисовали экран
- **Причина:** `FileListViewModel` меняет `FileItemSet` (выделение) и `PasteState` на месте и публикует в LiveData тот же объект; `State` и `StateFlow` сравнивают по `equals`, и тот же экземпляр для них — «без изменений»
- **Как правильно:** в состояние для Compose класть снимок (копию множества путей, копию `PasteState`), а не сам объект

## Неактивная `IconButton` в Compose: тест находит иконку, а не кнопку
- **Что случится:** `waitFor(By.desc(…)).isEnabled` у неактивной кнопки панели возвращает `true` — тест «Вставить» в архиве (`pasteIntoArchive_isDisabled`) падает, хотя кнопка серая
- **Причина:** у `IconButton(enabled = false)` описание `Icon(contentDescription = …)` не сливается в узел кнопки: в дереве accessibility остаётся отдельный некликабельный узел иконки 24 dp с этим описанием и `enabled = true` (обнаружено 2026-11-19)
- **Как правильно:** описание — на самой кнопке (`Modifier.semantics { contentDescription = … }`), у `Icon` — `null`; так сделано в `BarIcon` (`FileListTopBar.kt`)

## Compose в debug-сборке лагает — плавность проверять со сборкой R8
- **Что случится:** прокрутка списка в debug-сборке заметно дёргается, кажется регрессией после перевода на Compose
- **Причина:** Compose в debuggable-сборке без R8 в разы медленнее; RecyclerView этого почти не замечает. Замер 2026-11-19, папка из 400 файлов, 20 свайпов, `dumpsys gfxinfo`, телефон 60 Гц: Views debug — 0% рваных кадров, 90-й перцентиль 10 мс; Compose debug — 7%, 44 мс; Compose с R8 и без debuggable — 0,4%, 17 мс. Убрать `nestedScroll`-interop — не влияет
- **Как правильно:** плавность и производительность судить только по release-сборке: `installRelease` ставит её поверх debug с сохранением данных. Для замера на отдельной установке (другой пакет) выдать доступ: `adb shell appops set <пакет> MANAGE_EXTERNAL_STORAGE allow`, `adb shell pm grant <пакет> android.permission.POST_NOTIFICATIONS`

## Отступы под системные панели на главном экране
- **Что случится:** последний файл закрыт навигационной панелью, или отступ двойной, или список не уходит под панель (чек-лист 63); панель заезжает под строку состояния, тесты не попадают по её кнопкам
- **Причина:** слушатель insets на самом `ComposeView` не срабатывает, когда в его композиции есть что-то, читающее insets (вероятно, Compose ставит свой слушатель на этот же View) — отступы становятся нулевыми (обнаружено 2026-11-19). `WindowInsets.*` Compose на главном экране не используются: раньше родители-View пересобирали insets без типов, после их удаления переход на `WindowInsets` не проверялся
- **Как правильно:** `FileListActivity` ставит слушатель `OnApplyWindowInsetsListener` и флаги `layoutInStatusBar`, `layoutInNavigation` на `android.R.id.content` — `FrameLayout` AppCompat вокруг `ComposeView` из `setContent`; отступы системных панелей (`WindowInsetsCompat.Type.systemBars()`) идут параметром `windowInsets` в `FileListRoot` и `FileListScreen`, который раздаёт их частям экрана (`bottomInset` списка, отступы FAB). В `FileListScreen` и его частях не использовать `WindowInsets.*` Compose

## Клавиатура на главном экране
- **Что случится:** весь экран уезжает вверх, кнопки под полем остаются под клавиатурой (так было до 2026-11-22 с `adjustPan`); или экран сжимается вместе со списком
- **Причина:** без `windowSoftInputMode` система выбирает `adjustPan` и сдвигает окно ровно до строки с курсором. Высота клавиатуры (`Type.ime()`) — от низа окна и уже включает панель навигации. Compat-колбэк анимации insets (`ViewCompat.setWindowInsetsAnimationCallback`) на старых версиях ставил свой `OnApplyWindowInsetsListener` на View — поэтому платформенный колбэк, а не compat
- **Как правильно:** у `FileListActivity` — `adjustResize`; слушатель на `android.R.id.content` отдаёт клавиатуру отдельно (`imeInset`, px) — только окнам-страницам (`MftlrsPageContainer`, для панели снизу; диалог берёт клавиатуру из insets своего окна) и нижней панели `FileListScreen` (поле имени при сохранении), отступ — `max(панель навигации, клавиатура)`, не сумма. Высота идёт по кадрам из платформенного `WindowInsetsAnimation.Callback` (на время анимации конечное значение из слушателя откладывается до `onEnd`). Запаса сверх высоты не делать (решение владельца 2026-11-22)

## Окно по центру дрожит с клавиатурой — `animateContentSize`
- **Что случится:** в альбомной ориентации телефона окно по центру (было `MftlrsModal`) с полем в фокусе («+» → «Папка») непрерывно дёргается, кнопки мигают, клавиатура не выезжает; в logcat — `window_animation` окна приложения каждые ~100 мс (найдено 2026-11-25)
- **Причина:** `animateContentSize` на содержимом окна диалога (было на `CreatePages`): клавиатура меняет высоту окна, анимация высоты — размер окна, и они раскачивают друг друга
- **Как правильно:** анимировать размер содержимого (`AnimatedContent` с `SizeTransform`, `animateContentSize`, высота в `PageLayout`) — только в окне `Dialog` во весь экран (так сделан `PageDialog` в `ui/page/`, раньше — `MftlrsModal` с `isDialogFullScreen`) и в панели снизу (`PageSheet` — в окне экрана). Полноэкранное окно растянуто на весь экран, `Surface` по центру над клавиатурой (`safeDrawing`): меняется отступ и `Surface`, а не размер окна. Окно по размеру содержимого (`BasicAlertDialog`) — смена высоты только сразу. Раньше «во весь экран» держалось на `dialogMinWidth` и было неправдой по высоте: окно `BasicAlertDialog` с `usePlatformDefaultWidth = false` — во всю ширину, но по высоте по содержимому (найдено 2026-11-26 по дереву элементов: 1600×364 px на шаге «Создать»); исправлено явным режимом (2026-11-26). Проверять: окно с полем в фокусе в альбомной ориентации, logcat с фильтром `window_animation` — после открытия записей быть не должно

## Анимация высоты гонится за клавиатурой — `SizeTransform` при нехватке места
- **Что случится:** в альбомной ориентации телефона «+» → «Папка»: окно по центру прыгает вверх-вниз, кнопки то видны, то пропадают, на «←» — то же в обратную сторону. Записей `window_animation` в logcat нет (найдено 2026-11-26, по кадрам `adb exec-out screenrecord`)
- **Причина:** `AnimatedContent` с `SizeTransform` анимирует любое изменение своего размера, не только смену шага. Над клавиатурой шагу имени не хватает места (~155 dp из ~410 dp), высота содержимого упирается в ограничение, а оно меняется каждый кадр, пока клавиатура выезжает, — анимация каждый кадр начинается заново
- **Как правильно:** анимировать долю перехода, а не высоту: окна-страницы (`ui/page/PageLayout.kt`) в каждом кадре меряют страницы по месту и берут высоту между ними по доле `PageTransition` — клавиатура меняет высоту сразу. Было в «+» до перехода на страницы: `verticalScroll` снаружи `AnimatedContent` — содержимое меряется без ограничения высоты, его размер зависит только от шага; окно обрезает его по месту сразу, без анимации, не влезло — прокрутка. Внутри шагов своих `verticalScroll` не ставить: вложенная прокрутка с бесконечной высотой падает. Смотреть анимацию по кадрам: `adb exec-out screenrecord --output-format=h264 - > rec.h264` (в Git Bash), `ffmpeg -i rec.h264 -vf "mpdecimate,scale=400:-1,tile=6x5" -fps_mode vfr sheet_%02d.png`

## `fileListStateful` бросает, пока нет значения
- **Что случится:** `NullPointerException: <get-valueCompat>(...) must not be null` при открытии экрана
- **Причина:** `sortOptionsLiveData` присылает значение раньше `fileListLiveData`; `FileListViewModel.fileListStateful` — `valueCompat`, бросает на `null` (обнаружено UI-тестом 2026-11-19)
- **Как правильно:** в обработчиках, которые могут прийти раньше списка, читать `fileListLiveData.value?.value`

## Цвет верхней панели списка файлов не зависит от `colorAppBarSurface`
- **Что случится:** правка `colorAppBarSurface` в теме не меняет панель главного экрана
- **Причина:** главный экран на Compose (`FileListScreen`): фон панели и крошек — `colorScheme.surfaceContainer`, панель не прячется при прокрутке
- **Как правильно:** цвет панели менять в `filelist/ui/FileListScreen.kt` и `FileListTopBar.kt`

## `gradlew` без `JAVA_HOME`
- **Что случится:** `ERROR: JAVA_HOME is not set and no 'java' command could be found`
- **Причина:** JDK не в PATH
- **Как правильно:** подходит JDK из Android Studio: в PowerShell `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"` в той же команде перед `.\gradlew.bat`

## Смена цвета иконки — в нескольких местах
- **Что случится:** иконка в приложении одного цвета, а иконка в магазине или исходники `art/` — другого
- **Причина:** цвет записан в `values/colors.xml` (`launcher_icon_color`), в `art/launcher_icon.svg` и 4 SVG ярлыков, в `art/generate-png.sh` (фон иконки для магазина); PNG для магазинов выгружаются отдельно
- **Как правильно:** поменять цвет во всех местах, затем в `art/` запустить `generate-png.sh` и `deploy-png.sh` (bash, Inkscape 1.4 в PATH; на Windows — `C:\Program Files\Inkscape\bin`). Скрипты upstream были под Inkscape 1.0 — команды `FileSave`, `EditDelete` в 1.4 не работают, скрипт переписан. Передний слой рисуется из `art/launcher_icon_foreground.svg` — при правке формы папки в `launcher_icon.svg` поправить и его. `featureGraphic.png` — сплошная заливка цветом (ImageMagick: `magick -size 1024x500 xc:<цвет>`)

## Окно «Добавить на главный экран» — лаунчера, не наше
- **Что случится:** просят поменять цвет кнопки, размер или раскладку окна после «Создать ярлык», а в коде такого окна нет
- **Причина:** `ShortcutManagerCompat.requestPinShortcut` показывает окно лаунчера (на Infinix — XOS Launcher: большой квадрат с иконкой, кнопки своим акцентом); на Android 8+ без него ярлык не добавить, старый `INSTALL_SHORTCUT` лаунчеры игнорируют. Если ярлык с тем же id уже закреплён, лаунчер не обновит его иконку и название
- **Как правильно:** менять то, что от нас: своё окно до него (`CreateShortcutPage`), иконку и название в `ShortcutInfo` (`createShortcutInfo`, `ShortcutIcons.kt`); id ярлыка — новый на каждое создание

## Смена `applicationId` задевает не только `build.gradle`
- **Что случится:** ярлыки в лаунчере не открываются
- **Причина:** в `res/xml/shortcuts.xml` `android:targetPackage` записан строкой
- **Как правильно:** менять `applicationId` вместе с `targetPackage` в `shortcuts.xml`. Authority провайдеров и `BuildConfig.APPLICATION_ID` подтянутся сами. `namespace` и Kotlin-пакет от `applicationId` не зависят — их переименование отдельный вопрос ([decisions.md](decisions.md)). Строки действий `me.zhanghai.android.files.intent.action.*` можно оставить — это просто имена

## Настройки хранятся как Parcel — классы моделей менять осторожно
- **Что случится:** после обновления у пользователя молча пропадают серверы с паролями, закладки, стандартные папки, сортировка (общая и по папкам), папка по умолчанию, домашняя папка FTP-сервера — подставляются значения по умолчанию. Ошибки нет, приложение работает
- **Причина:** `ParcelValueSettingLiveData` (`settings/SettingLiveDatas.kt`) пишет объект через `Parcel.writeValue` → байты → Base64 → строка в SharedPreferences, читает обратно `readValue(appClassLoader)`. В байтах лежат полное имя класса (`me.zhanghai.android.files.settings.FileSortOptions`) и поля подряд, без имён: порядок, типы и состав полей `Storage` и наследников, `BookmarkDirectory`, `StandardDirectorySettings`, `FileSortOptions`, `Path`-классов (у пути внутри ещё и имя класса его файловой системы) — это формат хранения. Переименовали класс, перенесли в другой пакет, добавили, убрали или переставили поле — старые байты не читаются; `getValue` ловит исключение и молча отдаёт значение по умолчанию, а при следующей записи старое значение затирается. Те же настройки отдельных папок — `settings/PathSettings.kt`, отдельный файл SharedPreferences. Формат `Parcel` ещё и не обещан стабильным между версиями Android (upstream обходил разницу в Android 13 — длину перед значением)
- **Как правильно:** до первого релиза пользователей нет — классы меняем свободно, у себя на телефоне настройки сбросятся. После релиза — при любом таком изменении миграция в `app/AppUpgrader.kt` по `versionCode` (прочитать старые байты, записать новые) и поднять `versionCode`; примеры — удалённый `AppUpgraders.kt` в истории git. Надёжнее перейти на формат с именами полей (JSON, kotlinx.serialization) до релиза — задача в [todo.md](todo.md)

## Импорты NIO — из `java8.nio`, не из `java.nio`
- **Что случится:** код компилируется, но провайдеры не работают или типы не сходятся
- **Причина:** файловый бэкенд построен на бэкпорте `retrofile`; `java.nio.file.Path` и `java8.nio.file.Path` — разные типы
- **Как правильно:** `java8.nio.file.*`, `java8.nio.channels.*`, как в соседних файлах

## Зафиксированные версии библиотек
- **Что случится:** после «обновить всё» ломается анонимный вход SMB, FTP-сервер на старых API, тёмная тема диалога лицензий, полноэкранный просмотр
- **Причина:** часть версий зафиксирована намеренно, причины — в комментариях `app/build.gradle`
- **Как правильно:** таблица — [features.md](features.md), «Зафиксированные версии»; обновлять по одной и проверять

## Java-классы в пакетах библиотек
- **Что случится:** после обновления smbj, sshj, dav4jvm или Material сборка падает в `app/src/main/java/{at,com,net}/`
- **Причина:** эти классы лежат в чужих пакетах, чтобы достучаться до package-private API библиотек
- **Как правильно:** при обновлении такой библиотеки проверять её accessor-класс

## Release без ключа подписывается debug-ключом
- **Что случится:** release-APK собран и ставится, но подписан debug-ключом — такой нельзя публиковать: обновление поверх него с настоящим ключом не встанет
- **Причина:** `signing.gradle` берёт значения из `signing.properties`, затем из переменных `STORE_FILE`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, затем спрашивает в консоли (у Gradle daemon консоли нет — получается `null`). Если `storeFile` не нашёлся, `release` в `app/build.gradle` берёт `signingConfigs.debug` — чтобы локальная release-сборка ставилась поверх debug: пакет и подпись те же, данные сохраняются
- **Как правильно:** для публикации — `signing.properties` и `signing.jks` в корне (они в `.gitignore`; в git и документацию не класть) и проверить подпись APK (`apksigner verify --print-certs`). Для проверки на телефоне — `installRelease` и `installDebug`; debug называется «mftlrs debug» (`app/src/debug/res/values/strings.xml`)

## Вызовы локальной ФС могут уйти в root-процесс
- **Что случится:** операция неожиданно идёт через root-процесс или падает по таймауту 15 с
- **Причина:** `LinuxFileSystemProvider` — `RootableFileSystemProvider`: при `ROOT_STRATEGY = AUTOMATIC` вызов уходит в root-процесс, если путь «требует root». Процесс поднимается через Shizuku, а без него — через `su`
- **Как правильно:** отлаживая доступ к файлам, сначала смотреть настройку стратегии root и `provider/root/RootablePath.kt`
