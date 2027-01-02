/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.viewer.text

import android.os.Parcelable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.WriteFileResult
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.readAllBytes
import me.zhanghai.android.files.provider.common.size
import me.zhanghai.android.files.provider.ftp.checkFtpReadSize
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.toError
import me.zhanghai.android.files.util.toLoading
import java.io.IOException
import java.nio.charset.Charset

private val log = Logger("TextEditor")

private const val MAX_FILE_SIZE = 1024 * 1024L // он же — в R.string.text_editor_file_too_large

// Набранный текст — в поле, здесь — только номера его версий (TextEditorVersions): что изменено, что пишется, что в
// файле. Текст приходит из поля, когда нужен: сохранить, перезагрузить, вернуть правки
class TextEditorViewModel(val file: Path) : ViewModel() {
    private val _textState = MutableStateFlow<DataState<String>>(DataState.Loading()) // текст файла, без правок
    val textState = _textState.asStateFlow()

    private val _uiState = MutableStateFlow(TextEditorUiState())
    val uiState = _uiState.asStateFlow()

    private val _isDone = MutableStateFlow(false) // записалось, закрыть редактор
    val isDone = _isDone.asStateFlow()

    private val _events = Channel<TextEditorEvent>(Channel.UNLIMITED)
    val events: Flow<TextEditorEvent> = _events.receiveAsFlow()

    val pageStack = MftlrsPageStack("textEditor") // вопросы и кодировки; переживает поворот

    private val versions = TextEditorVersions()

    // Для textState: его новое значение приходит сборщику сразу, раньше, чем обновится uiState
    val isTextChanged: Boolean
        get() = versions.isChanged

    private var getFileContent: (() -> ByteArray)? = null // байты файла — для другой кодировки; null — не прочитан
    private var chosenCharset: Charset? = null // в чём читать файл; null — по метке или UTF-8
    private var readJob: Job? = null

    private var reading = TextReading() // как прочитан текст в поле: у возвращённых правок — не так, как файл

    private var queuedSave: TextEditorSave? = null // ждёт конца текущей записи
    private var isClosing = false // закрыть, когда запишется
    private var replacedEdits: TextEditorEdits? = null // правки, вместо которых в поле встал текст файла

    private var editTextSavedState: Parcelable? = null

    init {
        read(edits = null, charset = null) { readFile() }
    }

    // text — что в поле. Правки уходят, только когда файл прочитан: не прочитался — остаются на экране
    fun reload(text: String) {
        if (!_uiState.value.canReload) return
        read(editsOrNull(text), chosenCharset) { readFile() }
    }

    fun openEncodingPage(isForSaving: Boolean) {
        val uiState = _uiState.value
        val canOpen = if (isForSaving) uiState.canSaveInOtherEncoding else uiState.canChangeEncoding
        if (canOpen) pageStack.reset(TextEncodingPage(isForSaving))
    }

    // Прочитать файл в этой кодировке. Правки уходят, как при перезагрузке: они сделаны на тексте в прежней
    fun chooseEncoding(text: String, charset: Charset) {
        pageStack.close()
        val getFileContent = getFileContent
        if (getFileContent == null || !_uiState.value.canChangeEncoding) return
        if (!reading.needsEncoding && charset == reading.encoding.charset) return

        read(editsOrNull(text), charset, getFileContent)
    }

    internal suspend fun readEncodingSample(): EncodingSample? {
        val getFileContent = getFileContent ?: return null
        return withContext(Dispatchers.Default) { EncodingSample(getFileContent()) }
    }

    private fun editsOrNull(text: String): TextEditorEdits? =
        if (versions.isChanged) TextEditorEdits(text, reading) else null

    private fun readFile(): ByteArray {
        val size = file.size()
        if (size > MAX_FILE_SIZE) throw TextFileTooLargeException(size)
        val bytes = file.readAllBytes()
        file.checkFtpReadSize(bytes.size.toLong(), size) // иначе «Сохранить» записала бы начало файла вместо целого
        return bytes
    }

    private fun read(edits: TextEditorEdits?, charset: Charset?, getBytes: () -> ByteArray) {
        readJob?.cancel()
        _textState.value = _textState.value.toLoading()
        updateUiState()

        readJob = viewModelScope.launch {
            try {
                val bytes = runInterruptible(Dispatchers.IO) { getBytes() }
                val decoded = withContext(Dispatchers.Default) { decodeText(bytes, charset) }
                chosenCharset = charset
                onRead(bytes, decoded, edits)
            } catch (e: CancellationException) {
                log.d(e) { "Чтение ${file.toLogString()} отменено" }
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                onReadFailed(e, edits)
            }
        }
    }

    private fun onRead(bytes: ByteArray, decoded: DecodedText, edits: TextEditorEdits?) {
        log.d {
            "Прочитано ${bytes.size} Б, ${decoded.reading}, правки ${if (edits != null) "отложены" else "не было"}"
        }
        getFileContent = { bytes }
        reading = decoded.reading
        versions.onLoaded()
        if (edits != null) {
            replacedEdits = edits
            _events.trySend(TextEditorEvent.EditsReplaced)
        }
        readJob = null
        showText(decoded.text)
    }

    private fun onReadFailed(exception: Exception, edits: TextEditorEdits?) {
        log.w(exception) { "Файл ${file.toLogString()} не прочитан" }
        readJob = null
        if (edits != null) {
            _events.trySend(TextEditorEvent.ReloadFailed(exception))
            showText(edits.text)
        } else {
            _textState.value = _textState.value.toError(exception)
            updateUiState()
        }
    }

    // Поле возьмёт этот текст, если в нём нет правок
    private fun showText(text: String) {
        _textState.value = DataState.Success(text)
        updateUiState()
    }

    fun onEdited() {
        versions.onEdited()
        updateUiState()
    }

    // Что вернуть в поле — вместе с кодировкой, в которой их правили; то, что в нём сейчас (text), если это тоже правки,
    // можно будет вернуть так же
    fun restoreEdits(text: String): String? {
        val edits = replacedEdits ?: return null
        replacedEdits = editsOrNull(text)
        cancelReading()
        versions.onEdited()
        reading = edits.reading
        showText(edits.text)
        return edits.text
    }

    // false — не всё запишется как есть, сначала вопрос. request.isClosing — закрыть, когда запишется; не записалось —
    // остаться с правками. Другая кодировка — сразу и у текста: не записалось — следующее «Сохранить» тоже в ней
    internal fun save(text: String, windowTaskId: Int, request: SaveRequest = SaveRequest()): Boolean {
        val encoding = request.encodingName?.let { reading.encoding.changedTo(Charset.forName(it)) } ?: reading.encoding
        val question = getLossQuestion(text, encoding, request)
        if (question != null) {
            if (pageStack.top?.page != question) pageStack.open(question) // «Сохранить» нажали дважды подряд
            return false
        }
        pageStack.close()
        reading = TextReading(encoding, isChosen = !encoding.isDetected)
        if (request.isClosing) isClosing = true

        val save = TextEditorSave(text, encoding, windowTaskId)
        cancelReading()
        if (versions.onSave()) {
            write(save)
        } else {
            log.d { "Запись ещё идёт, следующая — после неё" }
            queuedSave = save
        }
        if (isClosing) showText(text) // правки, нажавшие «Сохранить» во время перезагрузки, снова на экране
        updateUiState()
        return true
    }

    private fun getLossQuestion(text: String, encoding: TextFileEncoding, request: SaveRequest): MftlrsPage? {
        if (reading.hasBadBytes && !request.areBadBytesAccepted) {
            return BadBytesPage(request, reading.encoding.charset.name())
        }
        val missing = missingCharacters(text, encoding.charset).ifEmpty { return null }
        return MissingCharactersPage(request, encoding.charset.name(), missingCharactersText(missing))
    }

    // Начинается сразу, в обход viewModelScope: редактор закроют — запись не пропадёт. Кодирует сама операция
    private fun write(save: TextEditorSave) {
        log.d { "Запись в ${save.encoding}" }
        val getContent = { encodeText(save.text, save.encoding) }
        FileJobService.write(file, getContent, application, save.windowTaskId) { onWritten(save, getContent, it) }
    }

    private fun onWritten(save: TextEditorSave, getContent: () -> ByteArray, result: WriteFileResult) {
        val queuedSave = queuedSave
        this.queuedSave = null
        val isNextWritten = versions.onWritten(result)
        log.d { "Запись: $result, следующая ${if (isNextWritten) "начата" else "не нужна"}" }

        if (result == WriteFileResult.WRITTEN) {
            getFileContent = getContent
            chosenCharset = save.encoding.charset.takeIf { !save.encoding.isDetected }
            _textState.value = DataState.Success(save.text)
        }
        if (isNextWritten && queuedSave != null) {
            write(queuedSave)
        } else {
            if (result == WriteFileResult.WRITTEN) {
                _events.trySend(TextEditorEvent.Saved)
                if (isClosing) _isDone.value = true
            }
            if (!_isDone.value) isClosing = false // закрывается — текст так и остаётся заблокированным
        }
        updateUiState()
    }

    // «Назад» и «←». Без правок и записи сюда не попадает: редактор закрывает Activity
    fun onBack() {
        when {
            isClosing -> isClosing = false // передумали; запись идёт дальше
            versions.hasUnsaved -> pageStack.reset(SaveChangesPage(file.name))
            versions.isWriting -> isClosing = true
        }
        updateUiState()
    }

    private fun cancelReading() {
        readJob?.cancel()
        readJob = null
    }

    private fun updateUiState() {
        val isIdle = !isClosing && !versions.isWriting
        // Текста нет (файл не прочитан или ещё читается) — в поле пусто, и запись стёрла бы файл
        val hasText = _textState.value is DataState.Success
        _uiState.value = TextEditorUiState(
            encodingName = reading.encoding.charset.name(),
            needsEncoding = reading.needsEncoding,
            isTextChanged = versions.isChanged,
            isClosing = isClosing,
            isBackHandled = versions.isChanged || versions.isWriting || isClosing,
            isFileMaybeBroken = versions.isFileMaybeBroken,
            canSave = hasText && !reading.needsEncoding && !isClosing && (!versions.isWriting || versions.hasUnsaved),
            canReload = isIdle,
            canChangeEncoding = hasText && isIdle,
            canSaveInOtherEncoding = hasText && !reading.needsEncoding && isIdle,
            canRestoreEdits = replacedEdits != null && !isClosing,
        )
    }

    fun setEditTextSavedState(editTextSavedState: Parcelable?) {
        this.editTextSavedState = editTextSavedState
    }

    fun removeEditTextSavedState(): Parcelable? {
        val savedState = editTextSavedState
        editTextSavedState = null
        return savedState
    }
}

data class TextEditorUiState(
    val encodingName: String = Charsets.UTF_8.name(),
    val needsEncoding: Boolean = false, // полоска «Файл не в UTF-8», править нельзя
    val isTextChanged: Boolean = false, // «*» в заголовке
    val isClosing: Boolean = false, // ждёт записи и закроется: текст заблокирован, крутилка
    val isBackHandled: Boolean = false, // «Назад» — TextEditorViewModel.onBack
    val isFileMaybeBroken: Boolean = false,
    val canSave: Boolean = false,
    val canReload: Boolean = false,
    val canChangeEncoding: Boolean = false,
    val canSaveInOtherEncoding: Boolean = false,
    val canRestoreEdits: Boolean = false,
)

sealed interface TextEditorEvent {
    data object Saved : TextEditorEvent

    data object EditsReplaced : TextEditorEvent // перезагрузили или сменили кодировку, правки — в «Вернуть правки»

    class ReloadFailed(val exception: Exception) : TextEditorEvent
}

private class TextEditorSave(val text: String, val encoding: TextFileEncoding, val windowTaskId: Int)

private class TextEditorEdits(val text: String, val reading: TextReading)

class TextFileTooLargeException(size: Long) : IOException("File size $size is too large")
