/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.getText
import me.zhanghai.android.files.file.isArchiveFile
import me.zhanghai.android.files.file.isSymbolicLinkTargetUnreadable
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.parseSymbolicLinkTargetInput
import me.zhanghai.android.files.file.supportsSymbolicLinks
import me.zhanghai.android.files.file.symbolicLinkTargetPath
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.filelist.data.FileItemSet
import me.zhanghai.android.files.filelist.data.PasteMode
import me.zhanghai.android.files.filelist.data.PasteState
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction
import me.zhanghai.android.files.filelist.ui.FileListBottomBarAction
import me.zhanghai.android.files.filelist.ui.FileListSelectionAction
import me.zhanghai.android.files.filelist.ui.isFileSelectable
import me.zhanghai.android.files.filelist.ui.page.linkkontext.CopyPathPage
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.ftp.client.certificateRejectedException
import me.zhanghai.android.files.provider.sftp.client.hostKeyChangedMessage
import me.zhanghai.android.files.settings.FileSortOptions
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.storage.createOrLog
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.asFileNameOrNull
import me.zhanghai.android.files.util.asPathNameOrNull
import java.net.URI

private val log = Logger("FileList")

// Логика главного экрана без LiveData и настроек: её вызывает FileListViewModel, проверяют
// unit-тесты (src/test).

// Кружок поверх готового списка папки: обновление идёт, а «Обновить» на панели нет (иначе крутится она). Список уже
// разложен — по его isLoading и isSearch
internal fun FileListUiState.Content.withRefreshOverlay(isShown: Boolean): FileListUiState.Content =
    copy(isRefreshing = isShown && !isLoading && !isSearch)

// Ошибка на месте списка — только если показать нечего: у папки нет прежнего списка (есть, пусть и пустой, — отметка на
// островке, RefreshFailure), поиск ничего не нашёл. Заготовки строк (isLoading) — только чтение папки с нуля. Готовый
// список папки (и пустой — «Пусто» остаётся) перечитывается под кружком обновления, когда и сколько он виден —
// isRefreshShown (RefreshIndicator, кружок поверх — если работу не показывает «Обновить» на панели или на отметке).
// Повтор после ошибки (isRereading без файлов: жест, «Повторить», папка изменилась) — так же: ошибка на экране до
// ответа, без заготовок (владелец, 2026-12-17); у поиска — до первой находки. Идущий поиск показывает крутящееся
// «Обновить» на панели, не список
internal fun FileListUiState.Content.withStatus(
    stateful: Stateful<List<FileItem>>,
    isSearching: Boolean,
    isRefreshShown: Boolean = false,
    isRereading: Boolean = false,
): FileListUiState.Content {
    val files = stateful.value
    val hasList = if (isSearching) !files.isNullOrEmpty() else files != null
    val isRetrying = isRereading && stateful is Loading && !hasList && error != null
    val isLoading = stateful is Loading && files == null && !isSearching && !isRetrying
    return copy(
        isRefreshing = !isLoading && !isSearching && isRefreshShown,
        isLoading = isLoading,
        error = when {
            isRetrying -> error
            hasList -> null
            else -> (stateful as? Failure)?.throwable
        },
        isEmpty = files?.isEmpty() == true && (stateful is Success || !isSearching),
    )
}

// Текст ошибки чтения папки или поиска, без имени: оно — открытой папки. Смена ключа сервера SFTP и неподтверждённый
// сертификат FTPS — свой текст: в нём сказано, что делать, у FileError для них только «Не удалось соединиться с сервером»
internal fun Throwable.errorText(context: Context): String =
    hostKeyChangedMessage()
        ?: certificateRejectedException()?.userMessage
        ?: toFileError().copy(fileName = null).getText(context)

// Результаты поиска не сортируются: остаются в порядке нахождения, «Папки первые» поиска только поднимает папки наверх.
// Файлы папки — FolderSorter
internal fun filterSearchFiles(
    files: List<FileItem>,
    showHiddenFiles: Boolean,
    searchDirectory: Path,
    isDirectoriesFirst: Boolean,
): List<FileItem> {
    val result = if (showHiddenFiles) files else files.filterNot { isFileHidden(it, searchDirectory) }
    return if (isDirectoriesFirst) result.sortedBy { !it.attributes.isDirectory } else result // сортировка стабильная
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

// Общие вид и сортировка — у папок без своих
internal data class ViewSortDefaults(
    val viewType: FileViewType,
    val sortOptions: FileSortOptions,
)

// Открытие панели «Вид и сортировка»: папка и общие вид и сортировка в этот момент
internal data class ViewSortOpening(
    val path: Path,
    val defaults: ViewSortDefaults,
)

// «Только для этой папки» включили после изменений: изменённое за это открытие панели остаётся в папке, общим —
// вернуть то, что было при открытии. null — возвращать нечего: не меняли, другая папка, панель не открывали
internal fun viewSortDefaultsToRestore(
    opening: ViewSortOpening?,
    path: Path,
    defaults: ViewSortDefaults,
): ViewSortDefaults? {
    if (opening == null || opening.path != path || opening.defaults == defaults) return null
    return opening.defaults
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
    val areAllFilesArchiveFiles = files.all { it.isArchiveFile }
    // «Выбрать все» — четвёртой, «Поделиться» — последней: не влезло в ряд — первой уходит под ⋮
    return buildList {
        if (!isAnyFileReadOnly) {
            add(FileListSelectionAction.CUT)
        }
        add(FileListSelectionAction.COPY) // и в архиве: «Извлечь» — только распаковка архива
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
        // Битую, без доступа к цели и папку не отправить (папка — не поток байтов), а молча пропустить — отправится
        // не всё отмеченное
        if (files.none { it.isSymbolicLinkTargetUnreadable || it.attributes.isDirectory }) {
            add(FileListSelectionAction.SHARE)
        }
    }
}

// Контекстное меню элемента — группы пунктов, между группами разделитель. В режиме выбора меню нет: действия над
// отмеченными — в островке. При выборе для другого приложения — без буфера, отправки и ярлыка. Были menu/file_item.xml
// и FileListAdapter
internal fun fileItemMenuActions(
    file: FileItem,
    isSelectionMode: Boolean,
    pickOptions: PickOptions?,
): List<List<FileItemMenuAction>> {
    if (isSelectionMode) return emptyList()

    val path = file.path
    val isPicking = pickOptions != null
    val isReadOnly = path.fileSystem.isReadOnly
    val isDirectory = file.attributes.isDirectory // и ссылка на папку
    // Битая или без доступа к цели: нечего открыть, отправить и запустить ярлыком. «Перейти к цели» без доступа —
    // строкой цели над меню
    val isBrokenLink = file.isSymbolicLinkTargetUnreadable
    val canOpen = !isDirectory && !isBrokenLink // папку открывает тап, отправить её нельзя
    return listOf(
        buildList {
            if (isFileSelectable(file, pickOptions)) add(FileItemMenuAction.SELECT)
        },
        buildList {
            // Тип неизвестен — в системном выборе были бы почти все приложения подряд: остаётся «Открыть как…»
            if (canOpen && file.mimeType != MimeType.GENERIC) add(FileItemMenuAction.OPEN_WITH)
            if (canOpen) add(FileItemMenuAction.OPEN_AS)
            if (canOpen && !isPicking) add(FileItemMenuAction.SHARE)
        },
        buildList {
            if (!isPicking && !isReadOnly) add(FileItemMenuAction.CUT)
            if (!isPicking) add(FileItemMenuAction.COPY) // и в архиве: «Извлечь» — только распаковка архива
            if (!isPicking && path.supportsSymbolicLinks) add(FileItemMenuAction.CREATE_LINK)
        },
        buildList {
            if (!isReadOnly) add(FileItemMenuAction.RENAME)
            if (!path.isArchivePath) add(FileItemMenuAction.ARCHIVE)
            if (!isPicking && file.isArchiveFile) add(FileItemMenuAction.EXTRACT)
        },
        buildList {
            add(FileItemMenuAction.COPY_PATH)
            if (isDirectory) add(FileItemMenuAction.ADD_BOOKMARK)
            if (!isPicking && !isBrokenLink) add(FileItemMenuAction.CREATE_SHORTCUT)
            add(FileItemMenuAction.PROPERTIES)
        },
        buildList {
            if (!isReadOnly) add(FileItemMenuAction.DELETE)
        },
    ).filter { it.isNotEmpty() }
}

// Меню элемента целиком: частые действия кнопками в ряд над пунктами, под ним — остальные группы
internal data class FileItemMenuLayout(
    val row: List<FileItemMenuAction>, // пусто — ряда нет
    val groups: List<List<FileItemMenuAction>>,
)

// Ряд начинается с этих трёх, порядок — как в островке выделения: у файла, папки и ссылки они на одних местах.
// Нет хоть одной — ряда нет, все три остаются пунктами в своих группах: внутри архива и на ФС только для чтения
// остаётся одно «Копировать», при выборе для другого приложения — одно «Переименовать»
private val MENU_ROW_ACTIONS = listOf(
    FileItemMenuAction.CUT,
    FileItemMenuAction.COPY,
    FileItemMenuAction.RENAME,
)
// Четвёртая кнопка — первое, что есть в меню: у файла «Поделиться», у папки (и ссылки на неё) «Добавить закладку».
// У битой ссылки нет ни того, ни другого — кнопок три
private val MENU_ROW_LAST_ACTIONS = listOf(
    FileItemMenuAction.SHARE,
    FileItemMenuAction.ADD_BOOKMARK,
)

internal fun fileItemMenuLayout(
    file: FileItem,
    isSelectionMode: Boolean,
    pickOptions: PickOptions?,
): FileItemMenuLayout {
    val groups = fileItemMenuActions(file, isSelectionMode, pickOptions)
    val isInMenu = { action: FileItemMenuAction -> groups.any { action in it } }
    if (!MENU_ROW_ACTIONS.all(isInMenu)) return FileItemMenuLayout(emptyList(), groups)

    val row = MENU_ROW_ACTIONS + listOfNotNull(MENU_ROW_LAST_ACTIONS.firstOrNull(isInMenu))
    return FileItemMenuLayout(row, groups.map { it - row }.filter { it.isNotEmpty() })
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
            log.d(e) { "Строка не разобрана как URI пути" }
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

// Окно «Удалить»: сколько чего — как в островке (ссылка отдельно, даже на папку: удаляется только она); общая папка —
// её путь один раз над списком, null — файлы из разных папок (поиск): путь у каждой строки. Вложенное не считается
internal data class DeleteSummary(
    val counts: SelectionCounts,
    val commonParent: Path?,
)

internal fun deleteSummary(files: Collection<FileItem>): DeleteSummary =
    DeleteSummary(selectionCounts(files), files.mapTo(mutableSetOf()) { it.path.parent }.singleOrNull())
