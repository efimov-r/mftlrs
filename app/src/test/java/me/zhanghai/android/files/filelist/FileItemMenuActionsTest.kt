/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.ADD_BOOKMARK
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.ARCHIVE
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.COPY
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.COPY_PATH
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.CREATE_LINK
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.CREATE_SHORTCUT
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.CUT
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.DELETE
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.EXTRACT
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.OPEN_AS
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.OPEN_WITH
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.PROPERTIES
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.RENAME
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.SELECT
import me.zhanghai.android.files.filelist.ui.FileItemMenuAction.SHARE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Контекстное меню элемента: какие пункты и в каких группах
class FileItemMenuActionsTest {
    @Test
    fun file() {
        val groups = fileItemMenuActions(file("/d/a.txt", mimeType = MimeType.TEXT_PLAIN), false, null)

        assertEquals(
            listOf(
                listOf(SELECT),
                listOf(OPEN_WITH, OPEN_AS, SHARE),
                listOf(CUT, COPY, CREATE_LINK),
                listOf(RENAME, ARCHIVE),
                listOf(COPY_PATH, CREATE_SHORTCUT, PROPERTIES),
                listOf(DELETE),
            ),
            groups,
        )
    }

    // Тип неизвестен: подходящих приложений не подобрать, сначала выбирают тип
    @Test
    fun unknownType_onlyOpenAs() {
        val groups = fileItemMenuActions(file("/d/data.xyz", mimeType = MimeType.GENERIC), false, null)

        assertEquals(listOf(OPEN_AS, SHARE), groups[1])
    }

    // Папку открывает тап, отправить её нельзя — без «Открыть с помощью», «Открыть как…» и «Поделиться»
    @Test
    fun directory_noOpenWithAndShare() {
        val expected = listOf(
            listOf(SELECT),
            listOf(CUT, COPY, CREATE_LINK),
            listOf(RENAME, ARCHIVE),
            listOf(COPY_PATH, ADD_BOOKMARK, CREATE_SHORTCUT, PROPERTIES),
            listOf(DELETE),
        )

        assertEquals(expected, fileItemMenuActions(directory("/d/sub"), false, null))
        assertEquals(expected, fileItemMenuActions(link("/d/link", "sub", isTargetDirectory = true), false, null))
    }

    @Test
    fun archive_canExtract() {
        val groups = fileItemMenuActions(file("/d/a.zip", mimeType = ZIP), false, null)

        assertEquals(listOf(RENAME, ARCHIVE, EXTRACT), groups[3])
    }

    // Внутри архива только чтение; копирование — «Копировать», архив в архиве не распаковывается
    @Test
    fun insideArchive_readOnly() {
        val entry = fileItem(archivePath("/d/b.zip", "x.txt"), mimeType = MimeType.TEXT_PLAIN)
        val innerArchive = fileItem(archivePath("/d/b.zip", "inner.zip"), mimeType = ZIP)

        assertEquals(
            listOf(
                listOf(SELECT),
                listOf(OPEN_WITH, OPEN_AS, SHARE),
                listOf(COPY),
                listOf(COPY_PATH, CREATE_SHORTCUT, PROPERTIES),
            ),
            fileItemMenuActions(entry, false, null),
        )
        assertEquals(fileItemMenuActions(entry, false, null), fileItemMenuActions(innerArchive, false, null))
    }

    // Битую нечего открыть, отправить и запустить ярлыком
    @Test
    fun brokenLink() {
        val groups = fileItemMenuActions(brokenLink("/d/link"), false, null)

        assertEquals(
            listOf(
                listOf(SELECT),
                listOf(CUT, COPY, CREATE_LINK),
                listOf(RENAME, ARCHIVE),
                listOf(COPY_PATH, PROPERTIES),
                listOf(DELETE),
            ),
            groups,
        )
    }

    // Действия над отмеченными — в островке
    @Test
    fun selectionMode_noMenu() {
        assertTrue(fileItemMenuActions(file("/d/a.txt"), true, null).isEmpty())
        assertTrue(fileItemMenuActions(file("/d/a.txt"), true, pickOptions(PickOptions.Mode.OPEN_FILE)).isEmpty())
    }

    // Выбор для другого приложения: без буфера, отправки, ярлыка и распаковки
    @Test
    fun picking_withoutClipboardShareShortcutExtract() {
        val pick = pickOptions(PickOptions.Mode.OPEN_FILE)

        assertEquals(
            listOf(
                listOf(SELECT),
                listOf(OPEN_WITH, OPEN_AS),
                listOf(RENAME, ARCHIVE),
                listOf(COPY_PATH, PROPERTIES),
                listOf(DELETE),
            ),
            fileItemMenuActions(file("/d/a.zip", mimeType = ZIP), false, pick),
        )
        assertEquals( // папка при выборе файла не выбирается
            listOf(
                listOf(RENAME, ARCHIVE),
                listOf(COPY_PATH, ADD_BOOKMARK, PROPERTIES),
                listOf(DELETE),
            ),
            fileItemMenuActions(directory("/d/sub"), false, pick),
        )
    }

    // Ряд кнопок у файла: три постоянные и «Поделиться»; его действия уходят из групп, опустевшие группы пропадают
    @Test
    fun layout_fileRow() {
        assertEquals(
            FileItemMenuLayout(
                row = listOf(CUT, COPY, RENAME, SHARE),
                groups = listOf(
                    listOf(SELECT),
                    listOf(OPEN_WITH, OPEN_AS),
                    listOf(CREATE_LINK),
                    listOf(ARCHIVE),
                    listOf(COPY_PATH, CREATE_SHORTCUT, PROPERTIES),
                    listOf(DELETE),
                ),
            ),
            fileItemMenuLayout(file("/d/a.txt", mimeType = MimeType.TEXT_PLAIN), false, null),
        )
    }

    // У папки и ссылки на папку четвёртая — «Добавить закладку», у битой ссылки четвёртой нет
    @Test
    fun layout_directoryAndLinksRow() {
        val directoryLayout = fileItemMenuLayout(directory("/d/sub"), false, null)

        assertEquals(listOf(CUT, COPY, RENAME, ADD_BOOKMARK), directoryLayout.row)
        assertEquals(listOf(COPY_PATH, CREATE_SHORTCUT, PROPERTIES), directoryLayout.groups[3])
        assertEquals(
            directoryLayout,
            fileItemMenuLayout(link("/d/link", "sub", isTargetDirectory = true), false, null),
        )
        assertEquals(listOf(CUT, COPY, RENAME), fileItemMenuLayout(brokenLink("/d/link"), false, null).row)
    }

    // Не все три — ряда нет, все пункты в группах: внутри архива только «Копировать», при выборе для другого
    // приложения только «Переименовать»
    @Test
    fun layout_incompleteRow_noRow() {
        val entry = fileItem(archivePath("/d/b.zip", "x.txt"))
        val pick = pickOptions(PickOptions.Mode.OPEN_FILE)
        val file = file("/d/a.txt")

        assertEquals(
            FileItemMenuLayout(emptyList(), fileItemMenuActions(entry, false, null)),
            fileItemMenuLayout(entry, false, null),
        )
        assertEquals(
            FileItemMenuLayout(emptyList(), fileItemMenuActions(file, false, pick)),
            fileItemMenuLayout(file, false, pick),
        )
    }

    @Test
    fun layout_selectionMode_noMenu() {
        assertEquals(FileItemMenuLayout(emptyList(), emptyList()), fileItemMenuLayout(file("/d/a.txt"), true, null))
    }
}
