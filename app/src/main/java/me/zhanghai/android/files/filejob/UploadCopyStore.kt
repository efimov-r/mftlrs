/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException

private const val CONTENT_NAME = "content"
private const val TARGET_NAME = "target" // есть — копия дописана
private const val NEW_TARGET_NAME = "target.new"
private const val INCOMPLETE_MARK = "incomplete"

// Копия файла, в которую пишет другое приложение. id — ещё и имя её папки и номер уведомления
internal class UploadCopy(
    val id: Int,
    val target: String, // адрес самого файла (URI)
    val directory: File,
    val isIncomplete: Boolean = false, // на телефоне кончилось место: могла записаться не целиком
) {
    val file = File(directory, CONTENT_NAME)
}

// Копии и их очередь на отправку; на диске — папка на копию. Дописанная заменяет прежнюю того же файла, отправляет их
// по одной операция этого файла. Процесс выгрузили: дописанные остались и ждут ответа, недописанные — мусор
internal class UploadCopyStore(private val directory: File) {
    private val written = mutableListOf<UploadCopy>() // по порядку: последняя — самая свежая
    private val sendingTargets = mutableSetOf<String>()
    private var lastId = 0

    init {
        val copies = directory.listFiles().orEmpty().mapNotNull { readCopy(it) }.sortedBy { it.writtenMillis }
        lastId = copies.maxOfOrNull { it.id } ?: 0
        written += copies
        copies.forEach { removeOlderThan(it) }
    }

    // Пустая копия, приложение в неё ещё не писало
    @Synchronized
    @Throws(IOException::class)
    fun create(target: String): UploadCopy {
        val copy = UploadCopy(++lastId, target, File(directory, "$lastId"))
        copy.directory.deleteRecursively()
        if (!copy.directory.mkdirs() || !copy.file.createNewFile()) throw IOException("Не создать ${copy.directory}")
        return copy
    }

    // Приложение дописало копию; isIncomplete — могло не хватить места. Прежние копии файла больше не нужны, кроме той,
    // что уже отправляется
    @Synchronized
    @Throws(IOException::class)
    fun add(copy: UploadCopy, isIncomplete: Boolean = false): UploadCopy {
        val writtenCopy = UploadCopy(copy.id, copy.target, copy.directory, isIncomplete)
        val newTargetFile = File(copy.directory, NEW_TARGET_NAME)
        newTargetFile.writeText(if (isIncomplete) "${copy.target}\n$INCOMPLETE_MARK" else copy.target)
        if (!newTargetFile.renameTo(File(copy.directory, TARGET_NAME))) {
            throw IOException("Не отметить ${copy.directory}")
        }

        written += writtenCopy
        if (copy.target !in sendingTargets) removeOlderThan(writtenCopy)
        return writtenCopy
    }

    // Дописанных копий нет ни у одного файла: искать нечего, адрес файла можно не считать
    val isEmpty: Boolean
        @Synchronized get() = written.isEmpty()

    // Самая свежая дописанная копия файла: пока она не отправлена, файл — это она
    @Synchronized
    fun find(target: String): UploadCopy? = written.lastOrNull { it.target == target }

    @Synchronized
    fun find(id: Int): UploadCopy? = written.find { it.id == id }

    // true — копия есть и файл ещё никто не отправляет: начать операцию
    @Synchronized
    fun startSending(target: String): Boolean = find(target) != null && sendingTargets.add(target)

    // Что отправлять операции: самая свежая копия, прежние она заменяет. null — нечего, операция этого файла кончилась
    @Synchronized
    fun nextToSend(target: String): UploadCopy? {
        val copy = find(target)
        if (copy != null) removeOlderThan(copy) else sendingTargets -= target
        return copy
    }

    // Операция кончилась, чем бы ни кончилась: что осталось, ждёт ответа
    @Synchronized
    fun stopSending(target: String) {
        sendingTargets -= target
        find(target)?.let { removeOlderThan(it) }
    }

    // Копии, которые никто не отправляет
    @Synchronized
    fun getWaiting(): List<UploadCopy> = written.filter { it.target !in sendingTargets }

    // Отправлена, не нужна или не дописана
    @Synchronized
    fun remove(copy: UploadCopy) {
        written.removeAll { it.id == copy.id }
        copy.directory.deleteRecursively()
    }

    private fun removeOlderThan(copy: UploadCopy) =
        written.takeWhile { it.id != copy.id }.filter { it.target == copy.target }.forEach { remove(it) }

    private fun readCopy(directory: File): UploadCopy? {
        val id = directory.name.toIntOrNull()
        val lines = File(directory, TARGET_NAME).takeIf { it.isFile }?.readLines()
        if (id == null || lines.isNullOrEmpty() || !File(directory, CONTENT_NAME).isFile) {
            directory.deleteRecursively()
            return null
        }
        return UploadCopy(id, lines[0], directory, isIncomplete = INCOMPLETE_MARK in lines.drop(1))
    }

    private val UploadCopy.writtenMillis: Long
        get() = File(directory, TARGET_NAME).lastModified()
}
