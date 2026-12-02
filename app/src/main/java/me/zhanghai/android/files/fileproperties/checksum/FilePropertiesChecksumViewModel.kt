/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileproperties.checksum

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.util.toHexString

// Суммы раздела «Контрольные суммы»: считаются по запросу, набор алгоритмов — за один проход по файлу. Посчитанные
// хранятся, пока открыты «Свойства» (ViewModel записи); отмена теряет только тот счёт, что шёл. Файл изменился
// (fileVersion) — посчитанное сбрасывается
class FilePropertiesChecksumViewModel(private val path: Path) : ViewModel() {
    private val _state = MutableStateFlow(ChecksumState())
    val state: StateFlow<ChecksumState> = _state.asStateFlow()

    private var job: Job? = null
    private var fileVersion: Any? = null

    fun setFileVersion(version: Any) {
        if (fileVersion != null && fileVersion != version) {
            cancel()
            _state.value = ChecksumState()
        }
        fileVersion = version
    }

    // Уже идёт счёт — ничего; посчитанное не пересчитывается. size ≤ 0 — прогресс неизвестен
    fun calculate(algorithms: Set<ChecksumAlgorithm>, size: Long) {
        if (job?.isActive == true) return
        val missing = algorithms - _state.value.checksums.keys
        if (missing.isEmpty()) return

        _state.update { it.copy(running = missing, progress = if (size > 0) 0f else null, failure = null) }
        job = viewModelScope.launch {
            try {
                val checksums = withContext(Dispatchers.IO) {
                    calculateChecksums(path, missing, size) { progress -> _state.update { it.copy(progress = progress) } }
                }
                _state.update { it.copy(checksums = it.checksums + checksums, running = emptySet()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _state.update { it.copy(running = emptySet(), failure = ChecksumFailure(missing, e)) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = emptySet(), progress = null) }
    }
}

data class ChecksumState(
    val checksums: Map<ChecksumAlgorithm, String> = emptyMap(),
    val running: Set<ChecksumAlgorithm> = emptySet(), // пусто — счёта нет
    val progress: Float? = null, // 0..1, null — неизвестен
    val failure: ChecksumFailure? = null,
)

class ChecksumFailure(val algorithms: Set<ChecksumAlgorithm>, val throwable: Throwable)

// Чтение блоками; между блоками — проверка отмены, прогресс — не чаще чем через 1 %
private suspend fun calculateChecksums(
    path: Path,
    algorithms: Set<ChecksumAlgorithm>,
    size: Long,
    onProgress: (Float) -> Unit,
): Map<ChecksumAlgorithm, String> {
    val messageDigests = algorithms.associateWith { it.createMessageDigest() }
    var readTotal = 0L
    var lastProgress = 0f

    path.newInputStream().use { inputStream ->
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            currentCoroutineContext().ensureActive()
            val readSize = inputStream.read(buffer)
            if (readSize == -1) break
            messageDigests.values.forEach { it.update(buffer, 0, readSize) }
            if (size <= 0) continue
            readTotal += readSize
            val progress = (readTotal.toFloat() / size).coerceAtMost(1f)
            if (progress - lastProgress >= 0.01f) {
                onProgress(progress)
                lastProgress = progress
            }
        }
    }
    return messageDigests.mapValues { it.value.digest().toHexString() }
}

private const val BUFFER_SIZE = 64 * 1024
