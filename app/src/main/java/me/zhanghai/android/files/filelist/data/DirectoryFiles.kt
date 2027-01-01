/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026, 2027.
 */

package me.zhanghai.android.files.filelist.data

import androidx.annotation.StringRes
import java8.nio.file.AccessDeniedException
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.observeChanges
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.archive.ArchiveFileNotFoundException
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.archive.outermostFile
import me.zhanghai.android.files.provider.common.causeChain
import me.zhanghai.android.files.provider.common.isReadable
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.ftp.isFtpPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.isOnMissingVolume
import me.zhanghai.android.files.provider.sftp.isSftpPath
import me.zhanghai.android.files.provider.webdav.isWebDavPath
import me.zhanghai.android.files.storage.ServerConnectionProblem
import me.zhanghai.android.files.storage.serverConnectionProblem
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException
import kotlin.coroutines.CoroutineContext

private val log = Logger("FileList")

// Вернулись в приложение, а источник о чужих изменениях не сообщает: список старше — перечитать
internal const val RETURN_FRESH_MILLIS = 10_000L

// Список папки, прочитанный раньше; readTimeMillis — когда, по часам
internal class DirectoryCopy<T>(val files: List<T>, val readTimeMillis: Long)

// Что известно о папке: список и насколько ему верить
internal data class DirectoryRead<T>(
    val stateful: Stateful<List<T>>,
    // Последнее чтение не вышло: держится и пока идёт повтор, и после стопа. Есть файлы — они от прежнего чтения
    val failure: Throwable? = null,
    val readTimeMillis: Long? = null, // когда прочитаны файлы, по часам; null — файлов нет
    val isRereading: Boolean = false, // на экране прежний список или ошибка, а папка читается заново
    val isAnswer: Boolean = false, // чтение только что кончилось; false — копия, «читается», прежнее после стопа
)

/**
 * The files of the directory, read at once, on [reloads] and when the directory changes. Changes
 * while the screen isn't shown ([isShown] is false) are only noted, and the directory is read
 * again once it's shown. A new read interrupts the unfinished one and doesn't wait for it to
 * end. Was FileListLiveData.
 * copy — список папки из кэша крошек: сразу как прочитанный, первое чтение — без «Загрузки» (список уже на экране).
 * stops — перечитывание прерывается, возвращается прежний список, а если прошлое чтение не вышло — и его ошибка (тап по
 * крутящемуся «Обновить»); чтение с нуля не прерывается — отдать нечего. returns — вернулись в приложение: SFTP, FTP и
 * WebDAV не сообщают о чужих изменениях, за архивом не следим — список старше RETURN_FRESH_MILLIS перечитывается.
 * upperDirectories — папки выше, от ближней, до корня хранилища: куда предложить уйти, если этой больше нет
 */
internal fun Path.directoryFiles(
    isShown: StateFlow<Boolean>,
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    returns: Flow<Unit>,
    copy: DirectoryCopy<FileItem>?,
    upperDirectories: List<Path>,
): Flow<DirectoryRead<FileItem>> =
    directoryReads(
        changes = observeChanges(isShown),
        isShown = isShown,
        reloads = reloads,
        stops = stops,
        returns = if (isSftpPath || isFtpPath || isWebDavPath || isArchivePath) returns else emptyFlow(),
        copy = copy,
        read = { readDirectoryFiles() },
        toFailure = { directoryFailure(it, upperDirectories) },
    )

// Чтения папки по командам, без самой папки — для тестов
internal fun <T> directoryReads(
    changes: Flow<Unit>,
    isShown: StateFlow<Boolean>,
    reloads: Flow<Unit>,
    stops: Flow<Unit>,
    returns: Flow<Unit>,
    copy: DirectoryCopy<T>?,
    read: suspend () -> List<T>,
    toFailure: suspend (Exception) -> Throwable,
    now: () -> Long = System::currentTimeMillis,
): Flow<DirectoryRead<T>> =
    channelFlow {
        val loads = Channel<Boolean>(Channel.CONFLATED) // true — прочитать, false — прервать перечитывание
        loads.trySend(true)
        // Чем кончилось последнее чтение (или копия): к этому возвращает стоп; null — папка читается с нуля
        var last = copy?.let { DirectoryRead(Success(it.files), readTimeMillis = it.readTimeMillis) }
        var isReading = false
        var isChangedWhileHidden = false
        launch { reloads.collect { loads.send(true) } }
        launch {
            changes.collect {
                if (isShown.value) {
                    loads.send(true)
                } else {
                    isChangedWhileHidden = true
                }
            }
        }
        launch {
            isShown.collect { shown ->
                if (shown && isChangedWhileHidden) {
                    isChangedWhileHidden = false
                    loads.send(true)
                }
            }
        }
        launch {
            returns.collect {
                val readTimeMillis = last?.readTimeMillis
                // Часы перевели назад — возраст отрицательный: тоже перечитать
                val isFresh = readTimeMillis != null && now() - readTimeMillis in 0..RETURN_FRESH_MILLIS
                if (!isReading && !isFresh) loads.send(true)
            }
        }
        launch {
            stops.collect {
                val stopped = last
                if (!isReading || stopped == null) return@collect
                isReading = false
                loads.send(false)
                send(stopped)
            }
        }

        var isSilentRead = false // копия уже отдана как «читается заново»
        last?.let {
            isSilentRead = true
            send(it.copy(isRereading = true))
        }
        var readJob: Job? = null
        loads.receiveAsFlow().collect { isLoad ->
            // Не collectLatest: он ждал бы конца отменённого чтения, а сервер может молчать до таймаута (gotchas.md).
            // Прежнее чтение дорабатывает рядом, его ответ отбрасывается
            readJob?.cancel()
            if (!isLoad) return@collect // стоп: прежнее уже отдано
            readJob = launch(start = CoroutineStart.UNDISPATCHED) {
                isReading = true
                val previous = last
                val previousFiles = previous?.stateful?.value
                if (isSilentRead) {
                    isSilentRead = false
                } else {
                    send(
                        DirectoryRead(
                            stateful = Loading(previousFiles),
                            failure = previous?.failure,
                            readTimeMillis = previous?.readTimeMillis,
                            isRereading = previous != null,
                        )
                    )
                }
                val result: DirectoryRead<T> = try {
                    val files = read()
                    DirectoryRead(Success(files), readTimeMillis = now())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Прерванное чтение сервера приходит ошибкой (gotchas.md): после стопа или нового чтения — не сбой
                    ensureActive()
                    val failure = toFailure(e)
                    if (failure is DirectoryNotFoundException) { // папки нет — и прежнего списка тоже
                        DirectoryRead(Failure(null, failure), failure)
                    } else {
                        DirectoryRead(Failure(previousFiles, failure), failure, previous?.readTimeMillis)
                    }
                }
                ensureActive()
                last = result
                isReading = false
                send(result.copy(isAnswer = true))
            }
        }
    }

/**
 * The path that couldn't be read as a directory is a file: a storage path, a server link or "Go
 * to" may point at one. The screen opens its parent instead, see FileListViewModel.
 */
class PathIsFileException(val path: Path, cause: Throwable) : IOException(path.toString(), cause)

// Чего нет: самой папки (удалили, переименовали), архива, внутри которого она, или карты памяти либо флешки
enum class MissingPlace(@StringRes val textRes: Int) {
    DIRECTORY(R.string.file_list_directory_not_found),
    ARCHIVE(R.string.file_list_archive_not_found),
    VOLUME(R.string.file_list_volume_not_found),
}

// Папки больше нет. existingDirectory — ближайшая папка выше, которая есть; null — идти некуда (нет и корня хранилища)
// или не узнать
class DirectoryNotFoundException(
    path: Path,
    val missingPlace: MissingPlace,
    val existingDirectory: Path?,
    cause: Throwable,
) : IOException(path.toString(), cause)

// Почему папка не прочиталась (или в ней не вышло искать): по пути файл, папки больше нет или сама ошибка. Папку спрашиваем ещё раз, только если
// источник ответил: после обрыва связи снова ждали бы таймаут. Внутри архива — не спрашиваем: про путь там знает
// оглавление
internal suspend fun Path.directoryFailure(exception: Exception, upperDirectories: List<Path>): Throwable {
    val reason = exception.toFileError().reason
    val isNotFound = reason == FileErrorReason.NOT_FOUND
    if (reason == FileErrorReason.CONNECTION_LOST) return exception // serverConnectionProblem отдаёт обрыв как OTHER
    if (isNotFound && outermostFile.isOnMissingVolume) {
        return DirectoryNotFoundException(this, MissingPlace.VOLUME, existingDirectory = null, exception)
    }
    if (isArchivePath) {
        if (!isNotFound) return exception
    } else {
        val problem = exception.serverConnectionProblem()
        if (problem != ServerConnectionProblem.NO_FOLDER && problem != ServerConnectionProblem.OTHER) return exception
    }
    return runInterruptible(Dispatchers.IO) {
        val missingArchiveFile =
            exception.causeChain().firstNotNullOfOrNull { it as? ArchiveFileNotFoundException }?.archiveFile
        if (!isArchivePath) {
            val attributes = readAttributesOrNull()
            if (attributes?.isRegularFile == true) return@runInterruptible PathIsFileException(this, exception)
            // FTP отвечает «не найдено» и на папку без доступа (550 — на всё сразу): она есть — значит, нет доступа
            if (isNotFound && isFtpPath && attributes?.isDirectory == true) {
                return@runInterruptible AccessDeniedException(toString()).apply { initCause(exception) }
            }
            if (!isNotFound || attributes != null) return@runInterruptible exception
        }
        val existingDirectory = nearestExistingDirectory(
            upperDirectories.filterNot { missingArchiveFile != null && it.isInsideArchive(missingArchiveFile) }
        ) { it.isExistingDirectory() }
        val missingPlace = if (missingArchiveFile != null) MissingPlace.ARCHIVE else MissingPlace.DIRECTORY
        DirectoryNotFoundException(this, missingPlace, existingDirectory, exception)
    }
}

// Ближайшая из папок выше (от ближней), которая есть; isExisting = null — не узнать: про остальные не спрашиваем,
// замолчавший сервер ждали бы до таймаута на каждой
internal fun nearestExistingDirectory(upperDirectories: List<Path>, isExisting: (Path) -> Boolean?): Path? {
    for (directory in upperDirectories) {
        val exists = isExisting(directory) ?: return null
        if (exists) return directory
    }
    return null
}

// Есть ли папка; null — не узнать. Своя память — ещё и читается ли: без root в /storage перейти некуда
private fun Path.isExistingDirectory(): Boolean? =
    try {
        readAttributes(BasicFileAttributes::class.java).isDirectory && (!isLinuxPath || isReadable)
    } catch (e: NoSuchFileException) {
        false
    } catch (e: IOException) {
        null
    }

private fun Path.readAttributesOrNull(): BasicFileAttributes? =
    try {
        readAttributes(BasicFileAttributes::class.java)
    } catch (e: IOException) {
        null
    }

// Путь внутри архива archiveFile, в том числе внутри архива в нём
private fun Path.isInsideArchive(archiveFile: Path): Boolean =
    generateSequence(this) { path -> if (path.isArchivePath) path.archiveFile else null }
        .drop(1)
        .any { it == archiveFile }

// Папка целиком, один раз, без слежения и «Загрузки» — для соседей свайпа (FolderCache): тот же список, что у
// directoryFiles
suspend fun Path.readDirectoryFiles(): List<FileItem> {
    val context = currentCoroutineContext()
    return runInterruptible(Dispatchers.IO) { readDirectory(this, context) }
}

// Blocking, call on a background thread. Отменённое чтение останавливается перед следующим файлом: рядом может идти новое
// чтение той же папки, а клиенты серверов отдают атрибуты из листинга один раз — брошенное забрало бы их у нового.
// По context, а не Thread.interrupted(): sshj и smbj флаг прерывания снимают
@Throws(IOException::class)
private fun readDirectory(directory: Path, context: CoroutineContext): List<FileItem> =
    directory.newDirectoryStream().use { directoryStream ->
        val fileList = mutableListOf<FileItem>()
        for (path in directoryStream) {
            context.ensureActive()
            try {
                fileList.add(path.loadFileItem())
            } catch (e: DirectoryIteratorException) {
                // TODO: Ignoring such a file can be misleading and we need to support files without
                //  information.
                log.d(e) { "Пропущен ${path.toLogString()}: не прочитан" }
            } catch (e: IOException) {
                log.d(e) { "Пропущен ${path.toLogString()}: не прочитан" }
            }
        }
        fileList
    }
