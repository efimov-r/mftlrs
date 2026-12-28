/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.data

import android.os.SystemClock
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.PathChangeEvent
import me.zhanghai.android.files.file.changeEvents
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.smb.isSmbPath
import kotlin.math.min

private val log = Logger("FolderCache")

// Копия соседа, за которым не следили надёжно, годится столько, мс: старше — перечитать, когда он стал соседом
internal const val NEIGHBOR_FRESH_MILLIS = 10_000L

// Изменение у соседа — перечитать после затишья, но не позже MAX_WAIT от первого изменения (папка с загрузкой).
// Затишье чуть дольше шага слежения (observeChanges шлёт не чаще раза в 1 с): иначе при непрерывных изменениях оно
// «наступало» бы перед каждым событием
internal const val NEIGHBOR_CHANGE_QUIET_MILLIS = 1_200L
internal const val NEIGHBOR_CHANGE_MAX_WAIT_MILLIS = 5_000L

internal enum class NeighborRead(val text: String) {
    ABSENT("копии нет"),
    CHANGED("изменилась"),
    OLD("копия старая"),
}

// Зачем перечитать соседа свайпа; null — копия годится. isWatched — за папкой с чтения копии надёжно следили (своя
// память: текущая папка или сосед)
internal fun neighborRead(hasCopy: Boolean, isChanged: Boolean, isWatched: Boolean, ageMillis: Long): NeighborRead? =
    when {
        !hasCopy -> NeighborRead.ABSENT
        isChanged -> NeighborRead.CHANGED
        !isWatched && ageMillis > NEIGHBOR_FRESH_MILLIS -> NeighborRead.OLD
        else -> null
    }

// Когда перечитать изменившегося соседа: после затишья, но не позже MAX_WAIT от первого изменения
internal fun neighborChangeReadAt(firstChangeMillis: Long, lastChangeMillis: Long): Long =
    min(lastChangeMillis + NEIGHBOR_CHANGE_QUIET_MILLIS, firstChangeMillis + NEIGHBOR_CHANGE_MAX_WAIT_MILLIS)

// Соседи свайпа — крошки слева и справа от текущей (FileListRoot, swipeTarget)
internal fun BreadcrumbData.swipeNeighbors(): List<Path> =
    listOfNotNull(paths.getOrNull(selectedIndex - 1), paths.getOrNull(selectedIndex + 1))

// Кэш списков папок крошек — при настройке «Листание папок свайпом» (decisions.md, «Сосед свежий»). Папка крошки
// открывается сразу со списком и тихо перечитывается (FileListViewModel); соседи свайпа держатся свежими в фоне: копии
// нет — читаем; своя память — следим (inotify) и перечитываем изменившееся; остальное — копия не старше
// NEIGHBOR_FRESH_MILLIS, когда папка стала соседом. За SMB не следим: слежение там — висящий запрос на сервере, который
// SMBJ не умеет отменить (SmbWatchService). Соседей читаем по одному и после первого настоящего чтения текущей папки — не
// мешая ей; ошибки — молча, в журнал debug. Всё — на главном потоке, чтение — на IO
internal class FolderCache(
    private val scope: CoroutineScope,
    private val isShown: StateFlow<Boolean>,
    private val isEnabled: () -> Boolean,
) {
    // readMillis — с включения телефона: возраст копии не зависит от перевода часов; время по часам — в copy, для
    // отметки «Список не обновлён». isWatched — с чтения копии за папкой надёжно следили; isChanged — изменилась после
    // чтения
    private class Entry(val copy: DirectoryCopy<FileItem>, val readMillis: Long, var isWatched: Boolean) {
        var isChanged = false
    }

    private class Watch(val createdMillis: Long) {
        var job: Job? = null
        var isReliable = false
        var changeCount = 0
        var firstChangeMillis = 0L
        var lastChangeMillis = 0L
        var readTimer: Job? = null
    }

    private val entries = mutableMapOf<Path, Entry>()
    private val watches = mutableMapOf<Path, Watch>()
    private var trail: Set<Path> = emptySet()
    private var current: Path? = null
    private var neighbors: List<Path> = emptyList()

    // Соседей проверить, когда текущая папка прочитается по-настоящему (не копия из кэша); до этого очередь стоит
    private var isRefreshPending = false

    private val readQueue = LinkedHashSet<Path>()
    private var readingPath: Path? = null
    private var readJob: Job? = null

    init {
        scope.launch { isShown.collect { if (it) onShown() } }
    }

    fun getCopy(path: Path): DirectoryCopy<FileItem>? = if (isEnabled()) entries[path]?.copy else null

    fun get(path: Path): List<FileItem>? = getCopy(path)?.files

    // Папки больше нет: её копию и копии папок внутри забыть, иначе они открывались бы как живые
    fun forget(path: Path) {
        if (entries.keys.removeAll { it == path || it.startsWith(path) }) log.d { "Копия забыта: ${path.toLogString()}" }
    }

    // Переход или новая цепочка: кэш — только папки цепочки, слежение — только за соседями
    fun setPosition(trail: List<Path>, current: Path, neighbors: List<Path>) {
        val isMoved = current != this.current || neighbors != this.neighbors
        this.trail = trail.toSet()
        this.current = current
        this.neighbors = neighbors
        if (!isEnabled()) {
            clear()
            return
        }
        entries.keys.retainAll(this.trail)
        if (!isMoved) return
        log.d { "Соседи ${current.toLogString()}: ${neighbors.joinToString { it.toLogString() }.ifEmpty { "—" }}" }
        isRefreshPending = true
        for (path in watches.keys.toList()) {
            if (path !in neighbors) stopWatch(path)
        }
        for (path in neighbors) {
            if (path !in watches) startWatch(path)
        }
        // Текущую ведёт основной список (directoryFiles), остальные без слежения
        for ((path, entry) in entries) {
            if (path != current && path !in watches) entry.isWatched = false
        }
        readQueue.retainAll(neighbors.toSet())
        if (readingPath != null && readingPath !in neighbors) {
            readJob?.cancel()
            readJob = null
            readingPath = null
        }
    }

    // Текущая папка прочитана (не копия из кэша): копия обновлена; первое чтение после перехода — проверить соседей
    fun onCurrentRead(path: Path, copy: DirectoryCopy<FileItem>) {
        if (!isEnabled() || path !in trail) return
        entries[path] = Entry(copy, now(), isWatched = path.isLinuxPath)
        if (path == current && isRefreshPending) {
            isRefreshPending = false
            neighbors.forEach { checkNeighbor(it) }
            drain()
        }
    }

    // Настройку включили или выключили
    fun onEnabledChanged() {
        if (!isEnabled()) {
            clear()
            return
        }
        for (path in neighbors) {
            if (path !in watches) startWatch(path)
        }
        if (!isRefreshPending) neighbors.forEach { checkNeighbor(it) }
    }

    private fun clear() {
        if (entries.isEmpty() && watches.isEmpty() && readJob == null) return
        log.d { "Кэш папок очищен" }
        entries.clear()
        watches.keys.toList().forEach { stopWatch(it) }
        readQueue.clear()
        readJob?.cancel()
        readJob = null
        readingPath = null
        isRefreshPending = false
    }

    private fun checkNeighbor(path: Path) {
        val entry = entries[path]
        val reason = neighborRead(
            hasCopy = entry != null,
            isChanged = entry?.isChanged == true,
            isWatched = entry?.isWatched == true,
            ageMillis = entry?.let { now() - it.readMillis } ?: 0L,
        ) ?: return
        requestRead(path, reason)
    }

    private fun startWatch(path: Path) {
        if (path.isSmbPath) return
        val watch = Watch(now())
        watches[path] = watch
        watch.job = scope.launch {
            path.changeEvents().collect { event ->
                when (event) {
                    PathChangeEvent.STARTED -> onWatchStarted(path, watch, isReliable = path.isLinuxPath)
                    PathChangeEvent.UNSUPPORTED -> onWatchStarted(path, watch, isReliable = false)
                    PathChangeEvent.CHANGED -> onChanged(path, watch)
                }
            }
        }
    }

    private fun stopWatch(path: Path) {
        val watch = watches.remove(path) ?: return
        watch.job?.cancel()
        watch.readTimer?.cancel()
    }

    // Надёжно следим только за своей памятью (inotify): SFTP, FTP, WebDAV видят лишь свои изменения, SAF — как сообщит
    // поставщик
    private fun onWatchStarted(path: Path, watch: Watch, isReliable: Boolean) {
        if (watches[path] !== watch) return
        watch.isReliable = isReliable
        log.d { "Слежение за соседом ${path.toLogString()}: ${if (isReliable) "надёжное" else "ненадёжное"}" }
        val entry = entries[path]
        if (entry != null) {
            // Копия из текущей папки — за ней следил основной список; прочитанная после начала слежения — тоже
            entry.isWatched = isReliable && (entry.isWatched || entry.readMillis >= watch.createdMillis)
        }
        if (!isRefreshPending) checkNeighbor(path)
    }

    private fun onChanged(path: Path, watch: Watch) {
        if (watches[path] !== watch) return
        watch.changeCount++
        entries[path]?.isChanged = true
        log.v { "Сосед изменился: ${path.toLogString()}" }
        // Экран скрыт — только отметка: перечитаем, когда вернётся (onShown)
        if (!isShown.value) return
        val now = now()
        if (watch.firstChangeMillis == 0L) watch.firstChangeMillis = now
        watch.lastChangeMillis = now
        watch.readTimer?.cancel()
        watch.readTimer = scope.launch {
            delay(neighborChangeReadAt(watch.firstChangeMillis, watch.lastChangeMillis) - now)
            watch.firstChangeMillis = 0L
            requestRead(path, NeighborRead.CHANGED)
        }
    }

    private fun onShown() {
        if (!isEnabled()) return
        for (path in neighbors) {
            if (entries[path]?.isChanged == true) requestRead(path, NeighborRead.CHANGED)
        }
    }

    private fun requestRead(path: Path, reason: NeighborRead) {
        // Читается сейчас — изменение после начала чтения заметит read() и попросит ещё раз
        if (!isEnabled() || path !in neighbors || path == readingPath || !readQueue.add(path)) return
        log.d { "Сосед в очередь: ${path.toLogString()}, ${reason.text}" }
        drain()
    }

    private fun drain() {
        if (isRefreshPending || readJob?.isActive == true || readQueue.isEmpty()) return
        readJob = scope.launch {
            // Отменённый (переход) не берёт из очереди: её уже читает новый, взятое пропало бы
            while (isActive) {
                val path = readQueue.firstOrNull() ?: break
                readQueue.remove(path)
                read(path)
            }
        }
    }

    private suspend fun read(path: Path) {
        val changeCount = watches[path]?.changeCount ?: 0
        val startMillis = now()
        readingPath = path
        val files = try {
            path.readDirectoryFiles()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Прерванное отменой чтение сервера приходит ошибкой ввода-вывода, а не отменой
            currentCoroutineContext().ensureActive()
            log.d(e) { "Сосед не прочитан: ${path.toLogString()}" }
            if (e is NoSuchFileException) entries.remove(path)
            return
        } finally {
            if (readingPath == path) readingPath = null
        }
        if (!isEnabled() || path !in trail) return
        val watch = watches[path]
        val isChangedSinceStart = watch != null && watch.changeCount != changeCount
        val copy = DirectoryCopy(files, System.currentTimeMillis())
        entries[path] = Entry(copy, now(), isWatched = watch?.isReliable == true).apply {
            isChanged = isChangedSinceStart
        }
        log.d { "Сосед прочитан: ${path.toLogString()}, ${files.size} шт. за ${now() - startMillis} мс" }
        if (isChangedSinceStart) requestRead(path, NeighborRead.CHANGED)
    }

    private fun now(): Long = SystemClock.elapsedRealtime()
}
