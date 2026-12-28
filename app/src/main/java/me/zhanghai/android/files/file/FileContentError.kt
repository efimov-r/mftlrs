/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemException
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.provider.common.causeChain
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.IOException

// Файл читается, а содержимое не разобрать: повреждён или формат не поддерживается (FileErrorReason.DAMAGED). cause —
// ответ разборщика, для журнала
class FileContentException(cause: Throwable) : IOException(cause)

// Разбор содержимого файла: картинка, звук, видео, APK, сведения о формате. Разборщики системы и библиотек не говорят,
// файл не прочитался или испорчен («setDataSource failed», «ApplicationInfo is null»), — см. contentError.
// isOpenedBySystem — файл в памяти устройства открывает система по пути, а не провайдер
internal suspend fun <T> readFileContent(path: Path, isOpenedBySystem: Boolean = false, read: suspend () -> T): T =
    try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive() // чтение прервали — причину не ищем
        throw contentError(path, e, isOpenedBySystem)
    }

// Настоящая причина: разборщик её не назвал — пробуем прочитать начало файла сами. Не читается — ошибка чтения, читается
// — FileContentException. Файл, открытый только провайдеру (root), системе недоступен — это «нет доступа»
internal suspend fun contentError(path: Path, error: Throwable, isOpenedBySystem: Boolean = false): Throwable =
    runInterruptible(Dispatchers.IO) {
        contentError(error) {
            path.newInputStream().use { it.read() }
            if (isOpenedBySystem && path.isLinuxPath && !path.toFile().canRead()) {
                throw AccessDeniedException(path.toString())
            }
        }
    }

internal fun contentError(error: Throwable, checkRead: () -> Unit): Throwable {
    if (!error.isReasonUnknown()) return error
    return try {
        checkRead()
        FileContentException(error)
    } catch (e: Exception) {
        if (e !== error) e.addSuppressed(error) // ответ разборщика — в журнал
        e
    }
}

// Причины, которые бывают и у разбора: «не поддерживается» — о формате, а не о хранилище, ошибка сертификата — о
// содержимом, а не о сервере
private val PARSING_REASONS = setOf(FileErrorReason.OTHER, FileErrorReason.UNSUPPORTED, FileErrorReason.NO_CONNECTION)

// Ошибка провайдера (FileSystemException) — уже о чтении, и ответ сервера в ней не теряем; не хватило памяти — не о файле
private fun Throwable.isReasonUnknown(): Boolean {
    val chain = causeChain()
    return chain.none { it is FileSystemException || it is FileContentException || it is Error } &&
        chain.fileErrorReason() in PARSING_REASONS
}
