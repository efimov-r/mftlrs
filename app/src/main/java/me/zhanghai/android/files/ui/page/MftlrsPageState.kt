/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

// Состояние страницы, которое переживает смену ширины окна (панель снизу ↔ диалог) и поворот: лежит в хранилище
// ViewModel записи стека, как ViewModel страницы. rememberSaveable так не может: ключ его значения — путь в композиции, а
// у панели (слой в окне Activity) и диалога (своё окно) путь разный — при переезде поле пустое (gotchas.md). Снимается
// вместе с записью. key — имя поля, уникальное в странице. Выгрузку процесса, как и стек, пока не переживает

// initialSelection — выделение при открытии (имя без расширения у переименования); по умолчанию курсор в конце
@Composable
fun rememberMftlrsPageTextFieldState(
    key: String,
    initialText: String = "",
    initialSelection: TextRange = TextRange(initialText.length),
): TextFieldState =
    viewModel(key = "$KEY_PREFIX$key") { PageStateHolder(TextFieldState(initialText, initialSelection)) }.value

@Composable
fun <T> rememberMftlrsPageState(key: String, initialValue: () -> T): MutableState<T> =
    viewModel(key = "$KEY_PREFIX$key") { PageStateHolder(mutableStateOf(initialValue())) }.value

// Любой объект на время жизни записи: ScrollState, снимок данных при открытии страницы
@Composable
fun <T : Any> rememberMftlrsPageObject(key: String, create: () -> T): T =
    viewModel(key = "$KEY_PREFIX$key") { PageStateHolder(create()) }.value

private const val KEY_PREFIX = "MftlrsPageState:"

private class PageStateHolder<T>(val value: T) : ViewModel()
