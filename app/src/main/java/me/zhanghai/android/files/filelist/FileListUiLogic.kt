/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.net.Uri
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.isArchiveFile
import me.zhanghai.android.files.file.isBrokenSymbolicLink
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.parseSymbolicLinkTargetInput
import me.zhanghai.android.files.file.supportsSymbolicLinks
import me.zhanghai.android.files.file.symbolicLinkTargetPath
import me.zhanghai.android.files.filelist.data.FileItemSet
import me.zhanghai.android.files.filelist.data.PasteMode
import me.zhanghai.android.files.filelist.data.PasteState
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.ui.FileListBottomBarAction
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction
import me.zhanghai.android.files.filelist.ui.page.linkkontext.CopyPathPage
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.settings.FileSortOptions
import me.zhanghai.android.files.storage.createOrLog
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.asFileNameOrNull
import me.zhanghai.android.files.util.asPathNameOrNull
import java.net.URI

// Логика главного экрана без LiveData и настроек: её вызывает FileListViewModel, проверяют
// unit-тесты (src/test).

internal fun fileListSubtitle(
    stateful: Stateful<List<FileItem>>,
    isSearching: Boolean,
): FileListUiState.Subtitle = when {
    stateful is Failure -> FileListUiState.Subtitle.Error
    stateful is Loading && !isSearching -> FileListUiState.Subtitle.Loading
    else -> {
        val files = stateful.value.orEmpty()
        val directoryCount = files.count { it.attributes.isDirectory }
        FileListUiState.Subtitle.Counts(directoryCount, files.size - directoryCount)
    }
}

// Ошибка на месте списка — только если файлов нет; иначе её показывает тост. isRefreshHeld — индикатор обновления
// держится после быстрой загрузки, кроме загрузки с нуля: у неё свой индикатор по центру
internal fun FileListUiState.Content.withStatus(
    stateful: Stateful<List<FileItem>>,
    isSearching: Boolean,
    isRefreshHeld: Boolean = false,
): FileListUiState.Content {
    val hasFiles = !stateful.value.isNullOrEmpty()
    val throwable = (stateful as? Failure)?.throwable
    val isLoading = stateful is Loading && !(hasFiles || isSearching)
    return copy(
        isRefreshing = !isLoading && (stateful is Loading || isRefreshHeld),
        isLoading = isLoading,
        errorText = if (hasFiles) null else throwable?.toString(),
        isEmpty = stateful is Success && !hasFiles,
    )
}

// searchDirectory — папка поиска, null вне поиска. Результаты поиска не сортируются: остаются в порядке
// нахождения, «Папки первые» поиска только поднимает папки наверх
internal fun filterAndSortFiles(
    files: List<FileItem>,
    showHiddenFiles: Boolean,
    sortOptions: FileSortOptions,
    searchDirectory: Path?,
    isSearchDirectoriesFirst: Boolean,
): List<FileItem> {
    var result = files
    if (!showHiddenFiles) {
        result = result.filterNot { isFileHidden(it, searchDirectory) }
    }
    return when {
        searchDirectory == null -> result.sortedWith(sortOptions.createComparator())
        isSearchDirectoriesFirst -> result.sortedBy { !it.attributes.isDirectory } // сортировка стабильная
        else -> result
    }
}

// Пропадает ли файл при выключенных скрытых. В поиске — и содержимое папок с точкой ниже папки поиска
// (`.git/config`). Этой же проверкой снимаются отметки при выключении скрытых
internal fun isFileHidden(file: FileItem, searchDirectory: Path?): Boolean =
    file.isHidden || searchDirectory != null && isInHiddenDirectory(file.path, searchDirectory)

// Скрытая — по точке в начале имени, как isHidden провайдеров; в архивах скрытых нет
private fun isInHiddenDirectory(path: Path, searchDirectory: Path): Boolean {
    if (path.isArchivePath) return false

    var parent = path.parent
    while (parent != null && parent != searchDirectory) {
        if (parent.fileName?.toString()?.startsWith('.') == true) return true
        parent = parent.parent
    }
    return false
}

// Действия островка выделения, по важности: что не влезло в ряд, уходит в ⋮ с конца списка. Были
// menu/file_list_select.xml и file_list_pick.xml. Островок виден с входа в режим: без выделенных — только «Выбрать
// все», при выборе для другого приложения — ещё «Выбрать» («Сохранить»), неактивная, пока ничего не отмечено
internal fun selectionBarActions(
    files: Collection<FileItem>,
    pickOptions: PickOptions?,
    currentPath: Path,
): List<FileListSelectionAction> {
    if (files.isEmpty() && pickOptions == null) {
        return listOf(FileListSelectionAction.SELECT_ALL)
    }
    if (pickOptions != null) {
        val isOpen = when (pickOptions.mode) {
            PickOptions.Mode.OPEN_FILE, PickOptions.Mode.OPEN_DIRECTORY, PickOptions.Mode.OPEN_ANY -> true
            PickOptions.Mode.CREATE_FILE -> false
        }
        return buildList {
            add(if (isOpen) FileListSelectionAction.OPEN else FileListSelectionAction.CREATE)
            if (pickOptions.allowMultiple) {
                add(FileListSelectionAction.SELECT_ALL)
            }
        }
    }
    val isAnyFileReadOnly = files.any { it.path.fileSystem.isReadOnly }
    val areAllFilesArchivePaths = files.all { it.path.isArchivePath }
    val areAllFilesArchiveFiles = files.all { it.isArchiveFile }
    // «Выбрать все» — четвёртой, «Поделиться» — последней: не влезло в ряд — первой уходит под ⋮
    return buildList {
        if (!isAnyFileReadOnly) {
            add(FileListSelectionAction.CUT)
        }
        add(if (areAllFilesArchivePaths) FileListSelectionAction.COPY_EXTRACT else FileListSelectionAction.COPY)
        if (!isAnyFileReadOnly) {
            add(FileListSelectionAction.DELETE)
        }
        add(FileListSelectionAction.SELECT_ALL)
        if (!currentPath.fileSystem.isReadOnly) {
            add(FileListSelectionAction.ARCHIVE)
        }
        if (areAllFilesArchiveFiles) {
            add(FileListSelectionAction.EXTRACT)
        }
        if (files.all { it.path.supportsSymbolicLinks }) {
            add(FileListSelectionAction.CREATE_LINK)
        }
        if (files.none { it.isBrokenSymbolicLink }) { // битую не отправить, а молча пропустить — отправится не всё отмеченное
            add(FileListSelectionAction.SHARE)
        }
    }
}

// Создавать ссылки в папке: хранилище их умеет и доступно на запись. Сама папка всё равно может отказать
// (supportsSymbolicLinks)
internal fun canCreateSymbolicLinksIn(directory: Path): Boolean =
    directory.supportsSymbolicLinks && !directory.fileSystem.isReadOnly

// Имя цели, введённой в поле шага «Ссылка»; пусто — цели нет или у неё нет имени («/»)
internal fun symbolicLinkTargetName(directory: Path, targetText: String): String =
    directory.parseSymbolicLinkTargetInput(targetText)?.fileName?.toString().orEmpty()

// Имя новой ссылки при смене цели: пока совпадает с именем прежней цели (руками не правили) — имя новой цели
internal fun followSymbolicLinkName(name: String, oldTargetName: String, newTargetName: String): String =
    if (name == oldTargetName) newTargetName else name

// «Перейти к цели» ссылки: папку — открыть, файл — открыть его папку и показать его. null — битая ссылка
internal data class SymbolicLinkNavigation(
    val directory: Path,
    val revealPath: Path?,
)

internal fun symbolicLinkNavigation(file: FileItem): SymbolicLinkNavigation? {
    val target = file.symbolicLinkTargetPath ?: return null
    if (file.attributes.isDirectory) return SymbolicLinkNavigation(target, null)
    val directory = target.parent ?: return null
    return SymbolicLinkNavigation(directory, target)
}

// «Копировать путь» элемента: у рабочей ссылки — выбор «путь ссылки / путь цели», иначе — копировать сразу (null).
// ⋮ и крошки копируют сразу: системные ссылки Android (/sdcard, /data/user/0) давали бы выбор почти везде
internal fun copyPathPage(file: FileItem): CopyPathPage? {
    val targetPath = file.symbolicLinkTargetPath ?: return null
    return CopyPathPage(file.path, targetPath)
}

// Подпись островка выделения: символическая ссылка считается отдельно, даже на папку и битая
internal data class SelectionCounts(
    val directoryCount: Int = 0,
    val fileCount: Int = 0,
    val linkCount: Int = 0,
)

internal fun selectionCounts(files: Collection<FileItem>): SelectionCounts {
    val linkCount = files.count { it.attributesNoFollowLinks.isSymbolicLink }
    val directoryCount = files.count {
        !it.attributesNoFollowLinks.isSymbolicLink && it.attributesNoFollowLinks.isDirectory
    }
    return SelectionCounts(directoryCount, files.size - directoryCount - linkCount, linkCount)
}

// Пути для операции над выделенными: без путей внутри другой выделенной папки — их обработает она (в
// результатах поиска можно отметить и папку, и найденное в ней). Символическая ссылка на папку не в счёт:
// операция берёт саму ссылку, а не содержимое
internal fun Collection<FileItem>.pathsWithoutNested(): List<Path> {
    val directories = filter { it.attributesNoFollowLinks.isDirectory }.map { it.path }
    return map { it.path }.filter { path -> directories.none { it != path && path.startsWith(it) } }
}

// Нижняя панель: были menu/file_list_paste.xml и file_list_pick_bottom.xml; null — панель скрыта
internal fun fileListBottomBar(
    pickOptions: PickOptions?,
    pasteState: PasteState,
    currentPath: Path,
): FileListUiState.BottomBar? {
    if (pickOptions != null) {
        return when (pickOptions.mode) {
            PickOptions.Mode.CREATE_FILE ->
                FileListUiState.BottomBar(
                    isVisible = true,
                    title = FileListUiState.BottomBarTitle.FileName,
                    action = FileListBottomBarAction.CREATE,
                    isActionEnabled = true,
                )
            // Цель ссылки — только в её хранилище: в чужом «Выбрать» неактивна с причиной
            PickOptions.Mode.OPEN_DIRECTORY, PickOptions.Mode.OPEN_ANY -> {
                val isAllowed = pickOptions.isStorageAllowed(currentPath)
                FileListUiState.BottomBar(
                    isVisible = true,
                    title = FileListUiState.BottomBarTitle.OpenDirectory(currentPath),
                    action = FileListBottomBarAction.OPEN,
                    isActionEnabled = isAllowed,
                    hintRes = if (isAllowed) null else R.string.file_list_paste_link_other_storage,
                )
            }
            PickOptions.Mode.OPEN_FILE -> null
        }
    }
    val files = pasteState.files
    if (files.isEmpty()) return null
    if (pasteState.mode == PasteMode.LINK) return linkBottomBar(files, currentPath)
    val areAllFilesArchivePaths = files.all { it.path.isArchivePath }
    val titleRes = when {
        pasteState.mode == PasteMode.MOVE -> R.string.file_list_paste_move_title
        areAllFilesArchivePaths -> R.string.file_list_paste_extract_title
        else -> R.string.file_list_paste_copy_title
    }
    return FileListUiState.BottomBar(
        isVisible = true,
        title = pasteTitle(titleRes, files),
        action = if (areAllFilesArchivePaths) FileListBottomBarAction.EXTRACT_HERE else FileListBottomBarAction.PASTE,
        isActionEnabled = !currentPath.fileSystem.isReadOnly,
    )
}

// «Копирование: a.txt и ещё 2» — что в буфере, по имени первого
private fun pasteTitle(@StringRes formatRes: Int, files: Collection<FileItem>): FileListUiState.BottomBarTitle.Paste =
    FileListUiState.BottomBarTitle.Paste(formatRes, files.first().name, files.size - 1)

// «Ссылка на a.txt». Нельзя, если хранилище не умеет ссылки или только для чтения, и если цели в другом хранилище —
// тогда под заголовком причина. Конкретная папка (папка пользователя) может отказать уже при создании
private fun linkBottomBar(files: Collection<FileItem>, currentPath: Path): FileListUiState.BottomBar {
    val reasonRes = when {
        !canCreateSymbolicLinksIn(currentPath) -> R.string.file_list_paste_link_not_supported
        files.any { it.path.fileSystem != currentPath.fileSystem } -> R.string.file_list_paste_link_other_storage
        else -> null
    }
    return FileListUiState.BottomBar(
        isVisible = true,
        title = pasteTitle(R.string.file_list_paste_link_title, files),
        action = FileListBottomBarAction.CREATE_LINKS,
        isActionEnabled = reasonRes == null,
        hintRes = reasonRes,
    )
}

// Выделить или снять files; true — выделение изменилось. files может быть этим же набором
internal fun FileItemSet.select(files: Collection<FileItem>, selected: Boolean): Boolean {
    if (files === this) {
        if (selected || isEmpty()) return false
        clear()
        return true
    }
    var changed = false
    for (file in files) {
        changed = changed or if (selected) add(file) else remove(file)
    }
    return changed
}

// Вырезать, копировать и ссылки не смешиваются: смена режима сбрасывает прежние файлы
internal fun PasteState.add(mode: PasteMode, files: Collection<FileItem>): Boolean {
    var changed = false
    if (this.mode != mode) {
        changed = this.files.isNotEmpty()
        this.files.clear()
        this.mode = mode
    }
    return this.files.addAll(files) or changed
}

// Ввод в диалоге имени или пути
internal sealed interface NameInput {
    data object Unchanged : NameInput // как было — закрыть диалог без действия

    data class Invalid(@StringRes val errorRes: Int) : NameInput

    data class Valid(val name: String) : NameInput
}

// Было FileNameDialogFragment.isNameValid(); name — уже без пробелов по краям
internal fun checkFileName(name: String, initialName: String?, hasFileWithName: (String) -> Boolean): NameInput =
    when {
        name == initialName -> NameInput.Unchanged
        name.isEmpty() -> NameInput.Invalid(R.string.file_name_error_empty)
        name.asFileNameOrNull() == null -> NameInput.Invalid(R.string.file_name_error_invalid)
        hasFileWithName(name) -> NameInput.Invalid(R.string.file_name_error_already_exists)
        else -> NameInput.Valid(name)
    }

// Было PathDialogFragment.isNameValid()
internal fun checkPathName(name: String, initialName: String?): NameInput =
    when {
        name == initialName -> NameInput.Unchanged
        name.isEmpty() -> NameInput.Invalid(R.string.file_list_path_error_empty)
        name.asPathNameOrNull() == null || name.toPathOrNull() == null ->
            NameInput.Invalid(R.string.file_list_path_error_invalid)
        else -> NameInput.Valid(name)
    }

// Путь или URI из поля «Перейти к…»; было в PathDialogFragment
internal fun String.toPathOrNull(): Path? {
    val uri = URI::class.createOrLog(this)
        // Also try to accept decoded path.
        ?: Uri.parse(this).let {
            URI::class.createOrLog(it.scheme, it.userInfo, it.host, it.port, it.path, it.query, it.fragment)
        }
    if (uri != null) {
        try {
            return Paths.get(uri)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
    if (startsWith('/')) {
        return Paths.get(this)
    }
    return null
}

// Имя архива по умолчанию: имя файла или общей папки; было в CreateArchiveDialogFragment
internal fun defaultArchiveName(files: Collection<FileItem>): String? {
    if (files.size == 1) {
        return files.single().path.fileName.toString()
    }
    val parent = files.mapTo(mutableSetOf()) { it.path.parent }.singleOrNull()
    return if (parent != null && parent.nameCount > 0) parent.fileName.toString() else null
}

// Текст подтверждения удаления; было в ConfirmDeleteFilesDialogFragment
internal sealed interface DeleteMessage {
    data class One(@StringRes val formatRes: Int, val name: String) : DeleteMessage

    data class Many(@PluralsRes val formatRes: Int, val count: Int) : DeleteMessage
}

internal fun deleteMessage(files: Collection<FileItem>): DeleteMessage {
    if (files.size == 1) {
        val file = files.single()
        val formatRes = if (file.attributesNoFollowLinks.isDirectory) {
            R.string.file_delete_message_directory_format
        } else {
            R.string.file_delete_message_file_format
        }
        return DeleteMessage.One(formatRes, file.name)
    }
    val allDirectories = files.all { it.attributesNoFollowLinks.isDirectory }
    val allFiles = files.none { it.attributesNoFollowLinks.isDirectory }
    val formatRes = when {
        allDirectories -> R.plurals.file_delete_message_multiple_directories_format
        allFiles -> R.plurals.file_delete_message_multiple_files_format
        else -> R.plurals.file_delete_message_multiple_mixed_format
    }
    return DeleteMessage.Many(formatRes, files.size)
}
