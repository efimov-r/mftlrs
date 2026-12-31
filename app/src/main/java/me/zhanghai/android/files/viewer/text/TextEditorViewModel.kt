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
import me.zhanghai.android.files.ui.page.MftlrsPageStack
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.toError
import me.zhanghai.android.files.util.toLoading
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

private val log = Logger("TextEditor")

private const val MAX_FILE_SIZE = 1024 * 1024L // он же — в R.string.text_editor_file_too_large

// Набранный текст — в поле, здесь — только номера его версий (TextEditorVersions): что изменено, что пишется, что в
// файле. Текст приходит из поля, когда нужен: сохранить, перезагрузить, вернуть правки
class TextEditorViewModel(val file: Path) : ViewModel() {
    private val _textState = MutableStateFlow<DataState<String>>(DataState.Loading()) // текст файла, без правок
    val textState = _textState.asStateFlow()

    private val _encoding = MutableStateFlow<Charset>(StandardCharsets.UTF_8)
    val encoding = _encoding.asStateFlow()

    private val _uiState = MutableStateFlow(TextEditorUiState())
    val uiState = _uiState.asStateFlow()

    private val _isDone = MutableStateFlow(false) // записалось, закрыть редактор
    val isDone = _isDone.asStateFlow()

    private val _events = Channel<TextEditorEvent>(Channel.UNLIMITED)
    val events: Flow<TextEditorEvent> = _events.receiveAsFlow()

    val questionStack = MftlrsPageStack("textEditor") // SaveChangesPage; переживает поворот

    private val versions = TextEditorVersions()

    // Для textState: его новое значение приходит сборщику сразу, раньше, чем обновится uiState
    val isTextChanged: Boolean
        get() = versions.isChanged

    private var getFileContent: (() -> ByteArray)? = null // байты файла — для другой кодировки; null — не прочитан
    private var readJob: Job? = null
    private var decodeJob: Job? = null

    private var queuedSave: TextEditorSave? = null // ждёт конца текущей записи
    private var isClosing = false // закрыть, когда запишется
    private var replacedText: String? = null // правки, вместо которых в поле встал текст файла

    private var editTextSavedState: Parcelable? = null

    init {
        read(edits = null)
    }

    // text — что в поле. Правки уходят, только когда файл прочитан: не прочитался — остаются на экране
    fun reload(text: String) {
        if (!_uiState.value.canReload) return
        read(edits = text.takeIf { versions.isChanged })
    }

    private fun read(edits: String?) {
        readJob?.cancel()
        decodeJob?.cancel()
        _textState.value = _textState.value.toLoading()
        updateUiState()

        readJob = viewModelScope.launch {
            try {
                val bytes = runInterruptible(Dispatchers.IO) {
                    val size = file.size()
                    if (size > MAX_FILE_SIZE) throw TextFileTooLargeException(size)
                    file.readAllBytes()
                }
                var encoding: Charset
                var text: String
                do {
                    encoding = _encoding.value
                    text = decode(bytes, encoding)
                } while (encoding != _encoding.value) // сменили, пока раскодировалось

                onRead(bytes, text, edits)
            } catch (e: CancellationException) {
                log.d(e) { "Чтение ${file.toLogString()} отменено" }
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                onReadFailed(e, edits)
            }
        }
    }

    private suspend fun decode(bytes: ByteArray, encoding: Charset): String =
        withContext(Dispatchers.Default) { String(bytes, encoding) }

    private fun onRead(bytes: ByteArray, text: String, edits: String?) {
        log.d { "Прочитано ${bytes.size} Б, правки ${if (edits != null) "отложены" else "не было"}" }
        getFileContent = { bytes }
        versions.onLoaded()
        if (edits != null) {
            replacedText = edits
            _events.trySend(TextEditorEvent.EditsReplaced)
        }
        readJob = null
        showText(text)
    }

    private fun onReadFailed(exception: Exception, edits: String?) {
        log.w(exception) { "Файл ${file.toLogString()} не прочитан" }
        readJob = null
        if (edits != null) {
            _events.trySend(TextEditorEvent.ReloadFailed(exception))
            showText(edits)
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

    // Есть правки — кодировка только для записи: текст в поле уже не из файла
    fun setEncoding(encoding: Charset) {
        if (versions.isWriting || encoding == _encoding.value) return
        _encoding.value = encoding
        val getFileContent = getFileContent
        if (getFileContent == null || readJob != null || versions.isChanged) return

        decodeJob?.cancel()
        decodeJob = viewModelScope.launch {
            val text = decode(withContext(Dispatchers.Default) { getFileContent() }, encoding)
            if (versions.isChanged || versions.isWriting) return@launch // начали править, пока раскодировалось
            showText(text)
        }
    }

    fun onEdited() {
        versions.onEdited()
        updateUiState()
    }

    // Что вернуть в поле; то, что в нём сейчас (text), если это тоже правки, можно будет вернуть так же
    fun restoreEdits(text: String): String? {
        val edits = replacedText ?: return null
        replacedText = text.takeIf { versions.isChanged }
        cancelReading()
        versions.onEdited()
        showText(edits)
        return edits
    }

    fun save(text: String, windowTaskId: Int) {
        val save = TextEditorSave(text, _encoding.value, windowTaskId)
        cancelReading()
        if (versions.onSave()) {
            write(save)
        } else {
            log.d { "Запись ещё идёт, следующая — после неё" }
            queuedSave = save
        }
        updateUiState()
    }

    // Ответ «Сохранить» при выходе: закрыть, когда запишется. Не записалось — остаться с правками
    fun saveAndClose(text: String, windowTaskId: Int) {
        questionStack.close()
        isClosing = true
        save(text, windowTaskId)
        showText(text) // правки, нажавшие «Сохранить» во время перезагрузки, снова на экране
    }

    // Начинается сразу, в обход viewModelScope: редактор закроют — запись не пропадёт. Кодирует сама операция
    private fun write(save: TextEditorSave) {
        val getContent = { save.text.toByteArray(save.encoding) }
        FileJobService.write(file, getContent, application, save.windowTaskId) { onWritten(save, getContent, it) }
    }

    private fun onWritten(save: TextEditorSave, getContent: () -> ByteArray, result: WriteFileResult) {
        val queuedSave = queuedSave
        this.queuedSave = null
        val isNextWritten = versions.onWritten(result)
        log.d { "Запись: $result, следующая ${if (isNextWritten) "начата" else "не нужна"}" }

        if (result == WriteFileResult.WRITTEN) {
            getFileContent = getContent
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
            versions.hasUnsaved -> questionStack.reset(SaveChangesPage(file.name))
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
        _uiState.value = TextEditorUiState(
            isTextChanged = versions.isChanged,
            isClosing = isClosing,
            isBackHandled = versions.isChanged || versions.isWriting || isClosing,
            isFileMaybeBroken = versions.isFileMaybeBroken,
            // Текста нет (файл не прочитан или ещё читается) — в поле пусто, и запись стёрла бы файл
            canSave = _textState.value is DataState.Success && !isClosing &&
                (!versions.isWriting || versions.hasUnsaved),
            canReload = isIdle,
            canChangeEncoding = isIdle,
            canRestoreEdits = replacedText != null && !isClosing,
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
    val isTextChanged: Boolean = false, // «*» в заголовке
    val isClosing: Boolean = false, // ждёт записи и закроется: текст заблокирован, крутилка
    val isBackHandled: Boolean = false, // «Назад» — TextEditorViewModel.onBack
    val isFileMaybeBroken: Boolean = false,
    val canSave: Boolean = false,
    val canReload: Boolean = false,
    val canChangeEncoding: Boolean = false,
    val canRestoreEdits: Boolean = false,
)

sealed interface TextEditorEvent {
    data object Saved : TextEditorEvent

    data object EditsReplaced : TextEditorEvent // перезагрузили, правки — в «Вернуть правки»

    class ReloadFailed(val exception: Exception) : TextEditorEvent
}

private class TextEditorSave(val text: String, val encoding: Charset, val windowTaskId: Int)

class TextFileTooLargeException(size: Long) : IOException("File size $size is too large")
