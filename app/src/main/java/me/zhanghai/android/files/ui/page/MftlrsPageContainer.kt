/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.content.res.Configuration
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.Insets
import me.zhanghai.android.files.ui.compose.MftlrsBottomSheet

// Ширина диалога по умолчанию — наибольшая у BasicAlertDialog: окна с полями и кнопками в ряд
val MFTLRS_DIALOG_WIDTH = 560.dp

// Вопросы с кнопками столбцом: на 560 dp кнопки слишком длинные
val MFTLRS_QUESTION_DIALOG_WIDTH = 400.dp

private const val WIDE_WINDOW_MIN_WIDTH_DP = 600

private val DIALOG_TOP_PADDING = 24.dp // без шапки
private val DIALOG_HEADER_TOP_PADDING = 8.dp
private val SHEET_BOTTOM_PADDING = 16.dp // под страницей CONTENT, в прокрутке
private val DIALOG_BOTTOM_PADDING = 24.dp

// Окно шире 600 dp: окна — диалогом по центру, панель мест — слева, всегда видна. Уже — панели снизу. Не только
// планшет: телефон в альбомной ориентации, DeX, широкое окно в split screen
val Configuration.isMftlrsWideWindow: Boolean
    get() = screenWidthDp >= WIDE_WINDOW_MIN_WIDTH_DP

// Окно стека страниц. Ширину решает сам: окно уже 600 dp — панель снизу (MftlrsBottomSheet), шире — диалог по центру во
// весь экран (PageDialog). Шапка («←», заголовок, «✕»), «Назад» (есть куда — назад, иначе закрыть), прокрутка CONTENT,
// отступы сверху и снизу, смена страниц и высоты — здесь, а не в страницах. Тап мимо и свайп панели вниз закрывают.
// Смена страницы и закрытие прячут клавиатуру. Ставить всегда, а не только когда окно открыто: панель уезжает с
// анимацией. dialogWidth — ширина диалога у этого стека; в узком окне ширину задаёт экран
@Composable
fun MftlrsPageContainer(
    stack: MftlrsPageStack,
    windowInsets: Insets, // px, системные панели — для панели снизу
    imeInset: Int, // px, клавиатура снизу окна вместе с панелью навигации: панель снизу растёт над ней
    dialogWidth: Dp = MFTLRS_DIALOG_WIDTH,
) {
    val entries by stack.entries.collectAsState()
    val isWide = LocalConfiguration.current.isMftlrsWideWindow
    val entryState = rememberPageEntryState(stack.id)
    val transitions = remember { PageTransitions() }
    val top = entries.lastOrNull()
    val transition = remember(top) { transitions.next(top, entries.size > 1) }

    SideEffect { entryState.onStackChanged(entries) }
    LaunchedEffect(transition) { transition?.run() }

    // Ширина сменилась без пересоздания Activity (DeX, окно в split screen): кадр без страниц — их состояние
    // сохраняется, в следующем кадре восстанавливается в другом контейнере (запись не может быть в двух местах сразу)
    var containerIsWide by remember { mutableStateOf(isWide) }
    LaunchedEffect(isWide) {
        if (containerIsWide == isWide) return@LaunchedEffect
        withFrameNanos {}
        containerIsWide = isWide
    }

    if (transition == null || containerIsWide != isWide) return

    val visible = top != null
    val scrimAlpha = pageScrimAlpha(transition)
    val content = @Composable { isDialog: Boolean ->
        PageStackContent(stack, transition, entryState, topId = top?.id, isWide = isWide, isDialog = isDialog)
    }
    if (isWide) {
        PageDialog(
            visible = visible,
            width = dialogWidth,
            scrimAlpha = scrimAlpha,
            onDismissRequest = { stack.close() },
            onBack = { stack.back() },
        ) {
            content(true)
        }
    } else {
        MftlrsBottomSheet(
            visible = visible,
            onDismissRequest = { stack.close() },
            onBack = { stack.back() },
            windowInsets = Insets.of(
                windowInsets.left, windowInsets.top, windowInsets.right, maxOf(windowInsets.bottom, imeInset),
            ),
            scrimAlpha = scrimAlpha,
        ) {
            content(false)
        }
    }
}

// Затемнение — у страницы; при смене страниц с разным затемнением — плавно, вместе со сдвигом
private fun pageScrimAlpha(transition: PageTransition): Float {
    val to = transition.to.entry.page.scrimAlpha
    val from = transition.from?.takeIf { transition.isRunning }?.entry?.page?.scrimAlpha ?: return to
    return if (from == to) to else lerp(from, to, transition.fraction)
}

// Шапка и страницы внутри окна: в своём окне у диалога свои фокус и клавиатура
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PageStackContent(
    stack: MftlrsPageStack,
    transition: PageTransition,
    entryState: PageEntryState,
    topId: Long?, // null — окно закрывается
    isWide: Boolean,
    isDialog: Boolean,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val from = transition.from?.takeIf { transition.isRunning }
    val toHeader = headerState(transition.to, isDialog)
    val fromHeader = from?.let { headerState(it, isDialog) }

    // Сразу, а не после анимации: поле уходящей страницы не держит клавиатуру. Новая страница с полем просит фокус
    // кадром позже
    LaunchedEffect(topId) {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    PageLayout(
        transition = transition,
        isCentered = isDialog,
        topArea = { side -> topArea(if (side === from) fromHeader!! else toHeader, isDialog) },
        header = {
            PageHeader(
                from = fromHeader,
                to = toHeader,
                fraction = { transition.fraction },
                onBack = { if (stack.top?.id == transition.to.entry.id) stack.back() },
                onClose = { stack.close() },
            )
        },
        page = { side ->
            entryState.Provide(side.entry) {
                PageBody(stack, side.entry, isWide = isWide, isDialog = isDialog)
            }
        },
        // Окно диалога и слой панели — вне FileListScreen: id из testTag страниц — со своим флагом
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    )
}

@Composable
private fun headerState(side: PageSide, isDialog: Boolean): PageHeaderState {
    val page = side.entry.page
    val title = page.title()
    return PageHeaderState(
        title = title,
        hasBack = side.hasBack,
        hasClose = isDialog && title != null && !side.hasBack && !page.hasCancel,
    )
}

// Место над страницей: шапка с отступом под ней; без шапки — ручка панели (она вне раскладки) или отступ диалога
private fun topArea(header: PageHeaderState, isDialog: Boolean): Dp =
    when {
        header.isShown -> (if (isDialog) DIALOG_HEADER_TOP_PADDING else 0.dp) + PAGE_HEADER_HEIGHT + PAGE_HEADER_GAP
        isDialog -> DIALOG_TOP_PADDING
        else -> 0.dp
    }

// CONTENT — в прокрутке, с отступом снизу внутри неё; FULL — на всё место, отступы снизу — у самой страницы (список)
@Composable
private fun PageBody(stack: MftlrsPageStack, entry: MftlrsPageEntry, isWide: Boolean, isDialog: Boolean) {
    val page = entry.page
    val scope = remember(isWide, stack, entry.id) { PageScopeImpl(isWide, stack, entry.id) }
    // Ключ — со своим префиксом: у страницы могут быть свои поля
    val scrollState = rememberMftlrsPageObject("container:scroll") { ScrollState(0) } // переживает переезд панель ↔ диалог
    val modifier = when (page.height) {
        MftlrsPageHeight.CONTENT ->
            Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(bottom = if (isDialog) DIALOG_BOTTOM_PADDING else SHEET_BOTTOM_PADDING)
        MftlrsPageHeight.FULL -> Modifier.fillMaxSize()
    }

    Column(modifier = modifier) {
        with(page) { scope.Content() }
    }
}

// Кнопку уходящей страницы могли нажать во время сдвига: она стек не трогает
private class PageScopeImpl(
    override val isWide: Boolean,
    private val stack: MftlrsPageStack,
    private val entryId: Long,
) : MftlrsPageScope {
    override fun open(page: MftlrsPage) {
        if (stack.top?.id == entryId) stack.open(page)
    }

    override fun back() {
        if (stack.top?.id == entryId) stack.back()
    }

    override fun close() {
        if (stack.entries.value.any { it.id == entryId }) stack.close()
    }
}
