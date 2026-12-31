/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java8.nio.file.CopyOption
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.asByteStringListPath
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.withInterruptCleared
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.asFileName
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.random.Random

private val log = Logger("FileJob")

internal const val TEMPORARY_NAME_PREFIX = ".mftlrs-tmp-"

private const val MAX_TEMPORARY_EXTENSION_LENGTH = 16 // байт: имя целиком — до 255, а после точки бывает что угодно

// Действия с файлами, из которых складывается замена; интерфейсом — чтобы порядок проверялся тестом
internal interface ReplacementOperations<P> {
    @Throws(IOException::class)
    fun copy(source: P, target: P) // не дописался — недописанный удаляет сама

    @Throws(IOException::class)
    fun rename(source: P, target: P, countsProgress: Boolean) // target свободен; только переименованием

    @Throws(IOException::class)
    fun renameOver(source: P, target: P) // в одной папке; на сервере прежний target сначала удаляется

    @Throws(IOException::class)
    fun delete(path: P)
}

// Замена файла: прежний цел, пока новый не готов целиком. Ошибка или ✕ — остаётся прежний, временный файл удаляется
internal class FileReplacement<P>(private val operations: ReplacementOperations<P>) {
    // Новый пишется рядом под именем temporary и встаёт на место прежнего
    @Throws(IOException::class)
    fun copy(source: P, target: P, temporary: P) {
        operations.copy(source, temporary)
        replace(temporary, target)
    }

    // То же, но новый пишет writeTemporary, а недописанный удаляется здесь
    @Throws(IOException::class)
    fun write(target: P, temporary: P, writeTemporary: (temporary: P) -> Unit) {
        var isWritten = false
        try {
            writeTemporary(temporary)
            isWritten = true
        } finally {
            if (!isWritten) deleteAfterFailure(temporary)
        }
        replace(temporary, target)
    }

    private fun replace(temporary: P, target: P) {
        var isReplaced = false
        try {
            if (Thread.interrupted()) throw InterruptedIOException()
            putInPlace(temporary, target)
            isReplaced = true
        } finally {
            if (!isReplaced) deleteAfterFailure(temporary)
        }
    }

    // Переименованием: прежний отходит под имя temporary и возвращается, если исходный на его место не встал.
    // Исходный всё время под своим именем: выгрузят процесс — он не потеряется
    @Throws(IOException::class)
    fun move(source: P, target: P, temporary: P) {
        operations.rename(target, temporary, countsProgress = false)

        var isMoved = false
        try {
            operations.rename(source, target, countsProgress = true)
            isMoved = true
        } finally {
            if (isMoved) deleteAfterFailure(temporary) else putBack(temporary, target)
        }
    }

    // Исходный удаляется последним. Не удалился — остаются оба: ошибка, но ничего не потеряно
    @Throws(IOException::class)
    fun moveByCopy(source: P, target: P, temporary: P) {
        copy(source, target, temporary)
        operations.delete(source)
    }

    // Сбой или ✕ посреди подмены: прежний уже может быть удалён, поэтому — ещё одна попытка, и ✕ её не прерывает
    private fun putInPlace(temporary: P, target: P) {
        try {
            operations.renameOver(temporary, target)
        } catch (e: IOException) {
            log.d(e) { "Замена: новый файл не встал на место прежнего, ещё одна попытка" }
            withInterruptCleared { operations.renameOver(temporary, target) }
        }
    }

    private fun putBack(temporary: P, target: P) {
        withInterruptCleared {
            try {
                operations.rename(temporary, target, countsProgress = false)
            } catch (e: IOException) {
                log.w(e) { "Замена: прежний файл не вернулся на место, остался под именем $temporary" }
            }
        }
    }

    private fun deleteAfterFailure(temporary: P) {
        withInterruptCleared {
            try {
                operations.delete(temporary)
            } catch (e: IOException) {
                log.w(e) { "Замена: временный файл $temporary не удалён" }
            }
        }
    }
}

// options — как у обычного копирования, без REPLACE_EXISTING
@Throws(IOException::class)
internal fun copyReplacing(source: Path, target: Path, options: Array<CopyOption>) {
    FileReplacement(PathReplacementOperations(options)).copy(source, target, getTemporaryPath(target))
}

@Throws(IOException::class)
internal fun moveReplacing(source: Path, target: Path, options: Array<CopyOption>) {
    val replacement = FileReplacement(PathReplacementOperations(options))
    if (source.fileSystem == target.fileSystem) {
        try {
            if (source.isLinuxPath) {
                // Сразу поверх прежнего, одним действием
                source.moveTo(target, *options, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } else {
                replacement.move(source, target, getTemporaryPath(target))
            }
            return
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            log.d(e) { "Замена при переносе: переименовать нельзя, копируется" }
        }
    }
    replacement.moveByCopy(source, target, getTemporaryPath(target))
}

@Throws(IOException::class)
internal fun writeReplacing(target: Path, writeTemporary: (temporary: Path) -> Unit) {
    val replacement = FileReplacement(PathReplacementOperations(emptyArray()))
    replacement.write(target, getTemporaryPath(target), writeTemporary)
}

private class PathReplacementOperations(private val options: Array<CopyOption>) : ReplacementOperations<Path> {
    override fun copy(source: Path, target: Path) {
        source.copyTo(target, *options)
    }

    override fun rename(source: Path, target: Path, countsProgress: Boolean) {
        val options = if (countsProgress) options else arrayOf(LinkOption.NOFOLLOW_LINKS)
        source.moveTo(target, *options, StandardCopyOption.ATOMIC_MOVE)
    }

    override fun renameOver(source: Path, target: Path) {
        source.moveTo(target, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.REPLACE_EXISTING)
    }

    override fun delete(path: Path) {
        path.deleteIfExists()
    }
}

// Скрытое имя в той же папке. Случайное: свободно ли, на сервере и в SAF узнавать долго
private fun getTemporaryPath(target: Path): Path {
    target.asByteStringListPath()
    return target.resolveSibling(getTemporaryName(target.fileNameByteString!!, Random.nextInt()))
}

// Расширение — прежнее: без него SAF дописал бы своё, и файл не нашёлся бы под этим именем
internal fun getTemporaryName(name: ByteString, code: Int): ByteString {
    val extension = name.asFileName().singleExtension
    val suffix = if (extension.length in 1..MAX_TEMPORARY_EXTENSION_LENGTH) ".$extension" else ""
    return "$TEMPORARY_NAME_PREFIX${code.toUInt().toString(16).padStart(8, '0')}$suffix".toByteString()
}
