/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.os.Parcelable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_SCRIM_ALPHA

// Ширина окна по умолчанию — наибольшая у BasicAlertDialog: окна с полями и кнопками в ряд
val MFTLRS_DIALOG_WIDTH = 560.dp

// Вопросы с кнопками столбцом: на 560 dp кнопки слишком длинные
val MFTLRS_QUESTION_DIALOG_WIDTH = 400.dp

// Страница окна: класс — одновременно ключ в стеке (MftlrsPageStack) и содержимое. Параметры — поля data class, в Parcel
// уходят только они: id и пути; крупное (списки, FileItemSet) — через ViewModel. Шапку, «Назад», прокрутку и отступы
// сверху и снизу даёт контейнер (MftlrsPageContainer), по бокам — сама страница. О контейнере страница знает только
// isWide; закрывается только через close(), назад — через back()
interface MftlrsPage : Parcelable {
    // Заголовок в шапке; null — без заголовка: без «←» шапки нет совсем
    @Composable
    fun title(): String? = null

    // Высота может зависеть от ширины окна: «Свойства» в панели снизу — FULL, в диалоге — BOUNDED
    fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.CONTENT

    // Узкое окно: true — диалог по центру, false — панель снизу. По центру — подтверждение и сообщение о проблеме, снизу
    // — где выбирают, вводят и листают (исключения — decisions.md, «Окна в узком окне»). Открыта со страницы в панели —
    // диалог над ней: панель на всю высоту (FULL) остаётся под ним, невысокая уходит и возвращается после него
    // (PageLayers)
    val isCentered: Boolean
        get() = false

    // Ширина окна в широком окне — диалога и окна у кнопки; не влезает — сколько есть места. В узком окне панель снизу
    // на всю ширину, это свойство не читается; диалог в узком окне (isCentered) — не шире MFTLRS_QUESTION_DIALOG_WIDTH:
    // кнопки в нём столбцом. У соседних страниц стека разная — окно меняет ширину вместе с высотой
    val dialogWidth: Dp
        get() = MFTLRS_DIALOG_WIDTH

    // Затемнение под окном: у «Вид и сортировка» меньше — список за окном должен быть виден
    val scrimAlpha: Float
        get() = MFTLRS_SCRIM_ALPHA

    // Своя «Отмена» на странице: «✕» в шапке диалога не нужен
    val hasCancel: Boolean
        get() = false

    // Тап мимо окна и свайп панели вниз закрывают окно. false — только кнопки страницы и «Назад»: вопрос, случайный
    // ответ на который дорог (объяснение перед запросом разрешения)
    val isDismissibleOutside: Boolean
        get() = true

    // Тап мимо диалога или окна у кнопки — шаг назад, а не закрыть окно целиком: вопрос поверх другой страницы (удаление
    // хранилища и закладки, смена доступа) закрывается сам. У панели снизу не читается: свайп вниз и тап мимо закрывают
    val isBackOnOutsideTap: Boolean
        get() = false

    // Панель снизу: содержимое, которое в начале, свайпом вниз тянет её за собой. false — только прокручивается, панель
    // закрывает свайп за ручку, шапку и кнопки: форма сервера — случайный взмах стёр бы введённое
    val isSheetDraggedByContent: Boolean
        get() = true

    @Composable
    fun MftlrsPageScope.Content()
}

enum class MftlrsPageHeight {
    // По содержимому: контейнер оборачивает страницу в verticalScroll, своего у страницы нет. Не влезло (клавиатура) —
    // прокручивается под шапкой
    CONTENT,

    // По содержимому, но не выше места; прокрутки контейнера нет. Длинная часть страницы (список) — в
    // Modifier.weight(1f, fill = false) внутри MftlrsChoice и прокручивается сама, кнопки остаются на месте. LazyColumn
    // так можно. Отступ снизу и место над клавиатурой — как у CONTENT
    BOUNDED,

    // Всё место: панель — до строки состояния, диалог — до краёв экрана. Страница с LazyColumn — только FULL: в
    // verticalScroll ленивый список падает. Прокрутка своя; низ окна под панелью навигации — MftlrsPageScope.contentPadding
    FULL,
}

// Что страница может у своего контейнера. Не ColumnScope, хотя страница стоит в Column контейнера: у ColumnScope
// DSL-маркер, и open() из вложенного Row без явного получателя не вызвать. Нужны weight и align — свой Column
interface MftlrsPageScope {
    val isWide: Boolean // окно шире 600 dp; читать, только если от этого зависит раскладка (флажок, кнопки в ряд)

    // Только для FULL: часть страницы под системными панелями (снизу — панель навигации, если окно до низа экрана).
    // Прокрутка страницы уходит под них: прибавить к contentPadding списка или к отступу внутри verticalScroll. У CONTENT
    // и в диалоге — нули
    val contentPadding: PaddingValues

    // Страница верхняя в открытом окне; уходящая — уже нет. Проверять в действии не от нажатия (Enter в поле): нажатия
    // уходящему окну не отдаёт контейнер
    val isOnTop: Boolean

    fun open(page: MftlrsPage) // новая страница сбоку

    fun back() // на страницу назад; с первой — закрыть

    fun backPast(page: MftlrsPage) // назад, сняв и эту страницу (последнюю такую в стеке); её нет — как back()

    fun backWithResult(result: Any) // назад, отдав результат странице, которая открыла эту (PageResultEffect)

    fun close() // закрыть окно целиком

    // Результат от страницы, открытой отсюда (backWithResult): onResult — один раз, когда эта страница снова на экране
    @Composable
    fun PageResultEffect(onResult: (Any) -> Unit)
}
