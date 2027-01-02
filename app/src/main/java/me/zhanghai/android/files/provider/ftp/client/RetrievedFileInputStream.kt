/*
 * Copyright (c) 2027 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.common.DelegateInputStream
import org.apache.commons.net.ftp.FTPClient
import java.io.IOException
import java.io.InputStream

private val log = Logger("Ftp")

// Содержимое файла с сервера. Конец файла в FTP — это закрытое соединение для данных, и обрыв выглядит так же. Отличает
// их итоговый ответ сервера: данные кончились — сначала он, и только потом «конец файла» или ошибка
internal class RetrievedFileInputStream(
    inputStream: InputStream,
    private val client: FTPClient,
    private val releaseClient: () -> Unit,
) : DelegateInputStream(inputStream) {
    private var isEnded = false // данные кончились, соединение для них закрыто
    private var failure: IOException? = null // чем кончились, если не концом файла
    private var isClosed = false // второй close() ждал бы ответа, которого не будет, и вернул бы клиента в пул дважды

    @Throws(IOException::class)
    override fun read(): Int = readOrEnd { super.read() }

    @Throws(IOException::class)
    override fun read(b: ByteArray): Int = read(b, 0, b.size)

    @Throws(IOException::class)
    override fun read(b: ByteArray, off: Int, len: Int): Int = readOrEnd { super.read(b, off, len) }

    @Throws(IOException::class)
    override fun skip(n: Long): Long = if (isEnded) 0 else client.cutOffOnTimeout { super.skip(n) }

    @Throws(IOException::class)
    override fun available(): Int = if (isEnded) 0 else super.available()

    private inline fun readOrEnd(read: () -> Int): Int {
        if (!isEnded) {
            val result = client.cutOffOnTimeout(read)
            if (result != -1) return result
            end()
        }
        failure?.let { throw it }
        return -1
    }

    private fun end() {
        isEnded = true
        try {
            super.close()
            if (!client.cutOffOnTimeout { client.completePendingCommand() }) failure = client.createReadException()
        } catch (e: IOException) {
            failure = e
        }
    }

    @Throws(IOException::class)
    override fun close() {
        if (isClosed) return
        isClosed = true

        try {
            if (!isEnded) closeBeforeEnd()
        } finally {
            releaseClient()
        }
    }

    // Файл нужен был не целиком (например, картинке хватило начала) — сервер ответит ошибкой, и это нормально
    private fun closeBeforeEnd() {
        isEnded = true
        super.close()
        if (client.isCutOff) return // соединения, из которого читать ответ, уже нет

        if (!client.cutOffOnTimeout { client.completePendingCommand() }) {
            log.d { "Чтение файла закрыто раньше конца, ответ сервера: ${client.replyString?.trim()}" }
        }
    }
}
