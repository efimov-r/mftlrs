/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.documents

import android.database.Cursor
import android.database.MatrixCursor
import android.os.Bundle
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java8.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.errorText
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.openFileDescriptor
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.filejob.UploadCopies
import me.zhanghai.android.files.filelist.data.DirectoryNotFoundException
import me.zhanghai.android.files.filelist.data.directoryFailure
import me.zhanghai.android.files.filelist.data.readDirectoryFiles
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import java.io.FileNotFoundException

private val log = Logger("Documents")

private val ROOT_COLUMNS = arrayOf(
    Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_ICON,
    Root.COLUMN_FLAGS,
)
private val DOCUMENT_COLUMNS = arrayOf(
    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
    Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
)

private const val ANSWER_MILLIS = 15_000L // системный выбор ждёт 20 с, дальше mftlrs для него завис
private const val SUBSCRIBE_MILLIS = 300L // системный выбор успевает подписаться на курсор, который получил

// Хранилища mftlrs в системном выборе файлов (DocumentsUI): его открывают другие приложения — «прикрепить», «открыть».
// Что показывать — переключатель на странице хранилища (Storage.isInSystemPicker). Выбранный файл можно читать и править;
// создать, удалить, переименовать и выбрать папку пока нельзя — docs/ai/todo.md. Войти на сервер отсюда нельзя, пароль и
// ключи — на странице сервера
class MftlrsDocumentsProvider : DocumentsProvider() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val directoryLists = DirectoryLists<FileItem>(scope)

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val context = context!!
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        for (root in documentRoots) {
            cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, root.documentId)
                .add(Root.COLUMN_DOCUMENT_ID, root.documentId)
                .add(Root.COLUMN_TITLE, root.getName(context))
                .add(Root.COLUMN_SUMMARY, context.getString(R.string.app_name))
                .add(Root.COLUMN_ICON, R.mipmap.launcher_icon)
                .add(Root.COLUMN_FLAGS, if (root.isLocal) Root.FLAG_LOCAL_ONLY else 0)
        }
        log.d { "Хранилища: ${cursor.count}, спросил $callingPackage" }
        return cursor
    }

    @Throws(FileNotFoundException::class)
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val document = requireDocument(documentId)
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        if (document.path == document.root.path) { // без сети: сервер может быть недоступен, а список хранилищ — нет
            cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, documentId)
                .add(Document.COLUMN_DISPLAY_NAME, document.root.getName(context!!))
                .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                .add(Document.COLUMN_FLAGS, 0)
            return cursor
        }

        val copy = UploadCopies.findAttributes(document.path)
        if (copy != null) { // тоже без сети: файл — это копия, её и читают
            val mimeType = MimeType.guessFromPath(document.path.toString())
            cursor.addDocument(
                document.root, document.path, mimeType.value, copy.size(), copy.lastModifiedTime().toMillis(),
                Document.FLAG_SUPPORTS_WRITE,
            )
        } else {
            cursor.addFile(document.root, answerInTime(document) { document.path.loadFileItem() })
        }
        return cursor
    }

    @Throws(FileNotFoundException::class)
    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val directory = requireDocument(parentDocumentId)
        val list = directoryLists.get(parentDocumentId) {
            try {
                directory.path.readDirectoryFiles()
            } catch (e: Exception) {
                log.w(e) { "Папка не прочитана: ${directory.path.toLogString()}" }
                throw directory.path.directoryFailure(e, upperDirectories = emptyList())
            }
        }
        log.d {
            "Папка ${directory.path.toLogString()}: ${list.files.size}, читается — ${list.reading != null}, " +
                "ошибка — ${list.failure != null}, спросил $callingPackage"
        }
        val cursor = DirectoryCursor(projection ?: DOCUMENT_COLUMNS, list.files.size)
        list.files.forEach { cursor.addFile(directory.root, it) }
        cursor.extras = Bundle().apply {
            if (list.reading != null) {
                putBoolean(DocumentsContract.EXTRA_LOADING, true)
                // Иначе на экране только «Ничего нет» и тонкая полоска
                if (list.files.isEmpty()) putString(DocumentsContract.EXTRA_INFO, context!!.getString(R.string.loading))
            }
            list.failure?.let { putString(DocumentsContract.EXTRA_ERROR, it.documentErrorText()) }
        }
        list.reading?.let { reading ->
            scope.launch {
                reading.join()
                delay(SUBSCRIBE_MILLIS)
                cursor.notifyRead()
            }
        }
        return cursor
    }

    @Throws(FileNotFoundException::class)
    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        val document = requireDocument(documentId)
        val modeBits = ParcelFileDescriptor.parseMode(mode)
        log.d { "Файл ${document.path.toLogString()}: открывает $callingPackage, режим $mode" }
        return if (modeBits == ParcelFileDescriptor.MODE_READ_ONLY) {
            answerInTime(document, onLate = { it.close() }) { document.path.openFileDescriptor(modeBits) }
        } else {
            openForWriting(document, modeBits, signal)
        }
    }

    // Без срока: «rw» сначала скачивает файл целиком, а 20 с ждёт только сам системный выбор — он файл заменяет, это
    // сразу. Опоздавший ответ пришлось бы закрыть самим: пустая копия ушла бы на место файла
    private fun openForWriting(document: RootedDocument, mode: Int, signal: CancellationSignal?): ParcelFileDescriptor =
        try {
            document.path.openFileDescriptor(mode, signal)
        } catch (e: OperationCanceledException) {
            log.d { "Файл ${document.path.toLogString()}: приложение передумало" }
            throw e
        } catch (e: Exception) {
            throw e.toFileNotFoundException(document)
        }

    // У ссылки — то, на что она ведёт; нечитаемая цель — сама ссылка. Есть ли на файл права, не узнаём: это запрос на
    // каждый файл
    private fun MatrixCursor.addFile(root: DocumentRoot, file: FileItem) {
        val attributes = file.attributes
        val modifiedMillis = attributes.lastModifiedTime().toMillis()
        if (attributes.isDirectory) {
            addDocument(root, file.path, Document.MIME_TYPE_DIR, size = null, modifiedMillis, flags = 0)
            return
        }

        val copy = UploadCopies.findAttributes(file.path)
        addDocument(
            root, file.path, file.mimeType.value,
            copy?.size() ?: attributes.size(),
            copy?.lastModifiedTime()?.toMillis() ?: modifiedMillis,
            if (attributes.isRegularFile) Document.FLAG_SUPPORTS_WRITE else 0,
        )
    }

    private fun MatrixCursor.addDocument(
        root: DocumentRoot,
        path: Path,
        mimeType: String,
        size: Long?,
        modifiedMillis: Long,
        flags: Int,
    ) {
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, DocumentId.of(root.storageId, path).toString())
            .add(Document.COLUMN_DISPLAY_NAME, path.name)
            .add(Document.COLUMN_MIME_TYPE, mimeType)
            .add(Document.COLUMN_SIZE, size)
            .add(Document.COLUMN_LAST_MODIFIED, modifiedMillis)
            .add(Document.COLUMN_FLAGS, flags)
    }

    private fun requireDocument(documentId: String): RootedDocument =
        findDocument(documentId)
            ?: throw FileNotFoundException(context!!.getString(MISSING_DOCUMENT_TEXT))

    // Ответ не позже ANSWER_MILLIS. Сервер молчит дольше — ошибка, а начатое кончится само по сроку провайдера; что оно
    // всё-таки открыло — onLate. Текст ошибки видит другое приложение: без пути и адреса сервера
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T : Any> answerInTime(document: RootedDocument, onLate: (T) -> Unit = {}, block: () -> T): T {
        val answer = scope.async { runCatching(block) }
        val result = runBlocking { withTimeoutOrNull(ANSWER_MILLIS) { answer.await() } }
        if (result == null) {
            log.w { "Нет ответа за $ANSWER_MILLIS мс: ${document.path.toLogString()}" }
            answer.invokeOnCompletion { e -> if (e == null) answer.getCompleted().onSuccess(onLate) }
            throw FileNotFoundException(context!!.getString(FileErrorReason.NO_RESPONSE.textRes))
        }
        return result.getOrElse { throw it.toFileNotFoundException(document) }
    }

    private fun Throwable.toFileNotFoundException(document: RootedDocument): FileNotFoundException {
        log.w(this) { "Файл не открыт: ${document.path.toLogString()}" }
        return FileNotFoundException(documentErrorText()).apply { initCause(this@toFileNotFoundException) }
    }

    private fun Throwable.documentErrorText(): String {
        val context = context!!
        return when {
            this is DirectoryNotFoundException -> context.getString(missingPlace.textRes)
            toFileError().reason == FileErrorReason.AUTHENTICATION ->
                context.getString(R.string.documents_error_authentication)
            else -> errorText(context)
        }
    }
}

private val MISSING_DOCUMENT_TEXT = FileErrorReason.NOT_FOUND.textRes

// Папка прочитана — сообщает прямо тем, кто держит курсор, и системный выбор спрашивает снова. Обычное
// setNotificationUri и notifyChange опаздывает на 10 с: столько Android держит уведомления процесса в фоне
private class DirectoryCursor(columns: Array<out String>, size: Int) : MatrixCursor(columns, size) {
    fun notifyRead() {
        onChange(false)
    }
}
