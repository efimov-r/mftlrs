/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Intent

// Как открыто окно главного экрана: от этого «Назад» в начальной папке и вопрос «Закрыть mftlrs?» (decisions.md,
// «Крошки-ссылки, реальный путь, „Назад“ и окна по способу открытия»)
enum class FileListLaunch {
    APP, // значок, «Открыть в новом окне»: «Назад» — вверх до корня хранилища, оттуда выход
    SHORTCUT, // ярлык папки, «Загрузки» из ярлыков значка
    OTHER_APP, // папка, архив, ссылка на сервер из другого приложения; выбор, ответа на который не ждут
    PICK; // выбор файла или папки с ответом — для другого приложения или для себя: выход — отмена

    // В начальной папке «Назад» — выход (TrailData.exitsAtStart)
    val exitsAtStart: Boolean
        get() = this != APP

    // Выход — по настройке «Выход по «Назад»» только в своих окнах; окно другого приложения и выбор закрываются сразу
    val asksOnExit: Boolean
        get() = this == APP || this == SHORTCUT

    companion object {
        // isSeparateWindow — окно в своей задаче (SeparateFileListActivity); isResultExpected — вызвавший ждёт ответ
        // (Activity.callingActivity)
        fun of(intent: Intent, isSeparateWindow: Boolean, isResultExpected: Boolean): FileListLaunch =
            when {
                intent.action in PICK_ACTIONS -> if (isResultExpected) PICK else OTHER_APP
                intent.action == FileListActivity.ACTION_VIEW_DOWNLOADS ||
                    intent.getBooleanExtra(FileListActivity.EXTRA_SHORTCUT, false) -> SHORTCUT
                isSeparateWindow -> OTHER_APP
                else -> APP
            }

        private val PICK_ACTIONS = setOf(
            Intent.ACTION_GET_CONTENT,
            Intent.ACTION_OPEN_DOCUMENT,
            Intent.ACTION_CREATE_DOCUMENT,
            Intent.ACTION_OPEN_DOCUMENT_TREE,
            FileListActivity.ACTION_PICK_LINK_TARGET,
        )
    }
}
