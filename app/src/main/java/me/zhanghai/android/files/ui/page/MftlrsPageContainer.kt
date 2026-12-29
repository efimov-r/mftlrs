/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.Insets

private const val WIDE_WINDOW_MIN_WIDTH_DP = 600

private val DIALOG_TOP_PADDING = 24.dp // без шапки
private val HEADER_TOP_PADDING = 8.dp // у панели снизу вместо него ручка
private val SHEET_BOTTOM_PADDING = 16.dp
private val DIALOG_BOTTOM_PADDING = 24.dp
private val POPOVER_TOP_PADDING = 16.dp // без шапки
private val POPOVER_BOTTOM_PADDING = 8.dp

// Окно шире 600 dp: окна — диалогом по центру, панель мест — слева, всегда видна. Уже — панели снизу. Не только
// планшет: телефон в альбомной ориентации, DeX, широкое окно в split screen
val Configuration.isMftlrsWideWindow: Boolean
    get() = screenWidthDp >= WIDE_WINDOW_MIN_WIDTH_DP

// Вид окна стека и куда оно растёт при смене высоты. isWindow — окно посреди экрана: ширина у страницы
// (MftlrsPage.dialogWidth), системных панелей под ним нет; иначе — до краёв и низа экрана
internal enum class PageFrame(val growth: PageGrowth, val isWindow: Boolean) {
    SHEET(PageGrowth.UP, isWindow = false), // панель снизу: узкое окно
    SCREEN(PageGrowth.DOWN, isWindow = false), // весь экран: Activity целиком из страниц (isFullScreen)
    DIALOG(PageGrowth.BOTH, isWindow = true), // диалог по центру: широкое, а у страницы isCentered — любое
    POPOVER(PageGrowth.DOWN, isWindow = true), // окно у кнопки: широкое, если у стека есть anchor
}

// Окно стека страниц. Ширину решает сам: окно уже 600 dp — панель снизу (PageSheet) или, у страницы с isCentered, диалог
// по центру — и над панелью того же стека (PageLayers); шире — диалог по центру во весь экран (PageDialog) или, если
// задан anchor, окно у этого элемента (PagePopover, без затемнения). Шапка («←», заголовок, «✕»), «Назад» (есть куда —
// назад, иначе закрыть), прокрутка CONTENT, отступы сверху и снизу, смена страниц и высоты — здесь, а не в страницах. Тап мимо и свайп панели вниз закрывают. Смена страницы и закрытие прячут
// клавиатуру. Первые 0,3 с на экране и пока уходит, окно нажатий не принимает, тап мимо — тоже (PagePressGuard).
// Ставить всегда, а не только когда окно открыто: панель уезжает с анимацией. Ширина окна в широком окне —
// у страницы (MftlrsPage.dialogWidth); в узком панель на всю ширину. isUnprompted — диалоги этого стека приложение
// показывает само, а не по нажатию (вопрос посреди операции, объяснение перед запросом разрешения): пока диалог
// появляется и уходит, «Назад» тоже не действует. opensWithActivity — Activity открыта ради этого окна: анимация
// появления ждёт первых кадров, иначе они, долгие, её съедают. isFullScreen — Activity целиком из этого стека: вместо
// панели снизу — весь экран (PageScreen), при любой ширине; страницы — как в узком окне (MftlrsPageScope.isWide = false),
// «←» есть и у первой, isCentered — диалогом поверх. Стек опустел — страница ещё на экране, Activity закрывает себя сама
@Composable
fun MftlrsPageContainer(
    stack: MftlrsPageStack,
    windowInsets: Insets, // px, системные панели — для панели снизу и окна у кнопки
    imeInset: Int, // px, клавиатура снизу окна вместе с панелью навигации: панель снизу растёт над ней
    anchor: MftlrsPageAnchor? = null,
    isUnprompted: Boolean = false,
    opensWithActivity: Boolean = false,
    isFullScreen: Boolean = false,
) {
    PageContainer(
        stack = stack,
        windowInsets = windowInsets,
        imeInset = imeInset,
        anchor = anchor,
        isUnprompted = isUnprompted,
        opensWithActivity = opensWithActivity,
        isFullScreen = isFullScreen,
        shownEntries = { entries, _ -> entries },
        onClose = { stack.close() },
    )
}

// Окно стека с постоянным корнем (панель мест): первая страница стека не снимается. В широком окне корень стоит на
// экране (MftlrsPageRoot в постоянной панели), а окно — диалог со страницами глубже; закрыть его — вернуться к корню. В
// узком окне — панель снизу со всем стеком: видна, если её открыли (isRootOpen) или в стеке есть страницы глубже
// корня — окно сузилось с открытым диалогом; тогда панель считается открытой (onRootOpenChange(true)), и «←» ведёт к
// корню, а не закрывает. Закрыть панель — onRootOpenChange(false) и вернуться к корню: при следующем открытии снова
// корень
@Composable
fun MftlrsRootPageContainer(
    stack: MftlrsPageStack,
    isRootOpen: Boolean,
    onRootOpenChange: (Boolean) -> Unit,
    windowInsets: Insets, // px
    imeInset: Int, // px
) {
    val entries by stack.entries.collectAsState()
    val isWide = LocalConfiguration.current.isMftlrsWideWindow
    val isDeepInSheet = !isWide && entries.size > 1
    val currentOnRootOpenChange by rememberUpdatedState(onRootOpenChange)

    LaunchedEffect(isDeepInSheet, isRootOpen) {
        if (isDeepInSheet && !isRootOpen) currentOnRootOpenChange(true)
    }

    PageContainer(
        stack = stack,
        windowInsets = windowInsets,
        imeInset = imeInset,
        anchor = null,
        isUnprompted = false,
        opensWithActivity = false,
        isFullScreen = false,
        shownEntries = { entries, isWide ->
            when {
                isWide -> entries.drop(1)
                isRootOpen || entries.size > 1 -> entries
                else -> emptyList()
            }
        },
        onClose = {
            stack.backToRoot()
            currentOnRootOpenChange(false)
        },
    )
}

// Корень стека на экране — в постоянной панели широкого окна (панель мест слева): без шапки, «Назад» и закрытия, на всё
// место modifier. contentPadding — часть места под системными панелями: страница (FULL) прокручивается под них, как в
// панели снизу. Страницы глубже открываются в окне MftlrsRootPageContainer; состояние корня (прокрутка) — то же, что в
// панели снизу узкого окна. Корня нет — пусто
@Composable
fun MftlrsPageRoot(
    stack: MftlrsPageStack,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val entries by stack.entries.collectAsState()
    val entryState = rememberPageEntryState(stack.id)
    val root = entries.firstOrNull()

    SideEffect { entryState.onStackChanged(entries) }

    // Окно стало широким без пересоздания Activity: в этом кадре корень ещё в панели снизу — его хранилище (прокрутку
    // списка) двум местам сразу не давать
    var isReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        isReady = true
    }

    if (root == null || !isReady) return

    val currentContentPadding by rememberUpdatedState(contentPadding)
    val scope = remember(stack, root.id) {
        PageScopeImpl(
            isWide = true,
            actions = PageActions(stack, root.id, onBack = {}, onClose = {}),
            readContentPadding = { currentContentPadding },
        )
    }
    entryState.Provide(root) {
        Column(modifier = modifier) {
            with(root.page) { scope.Content() }
        }
    }
}

// Общее у окон стека. shownEntries — какие записи стека в этом окне (у стека с корнем в широком окне — без корня),
// onClose — закрыть окно целиком
@Composable
private fun PageContainer(
    stack: MftlrsPageStack,
    windowInsets: Insets,
    imeInset: Int,
    anchor: MftlrsPageAnchor?,
    isUnprompted: Boolean,
    opensWithActivity: Boolean,
    isFullScreen: Boolean,
    shownEntries:(entries: List<MftlrsPageEntry>, isWide: Boolean) -> List<MftlrsPageEntry>,
    onClose: () -> Unit,
) {
    val entries by stack.entries.collectAsState()
    val isWide = !isFullScreen && LocalConfiguration.current.isMftlrsWideWindow
    val shown = shownEntries(entries, isWide)
    val entryState = rememberPageEntryState(stack.id)
    val currentShownEntries by rememberUpdatedState(shownEntries)
    val currentIsWide by rememberUpdatedState(isWide)
    val currentHasBack by rememberUpdatedState(shown.size > 1)
    val currentOnClose by rememberUpdatedState(onClose)

    SideEffect { entryState.onStackChanged(entries) }

    // Ширина сменилась без пересоздания Activity (DeX, окно в split screen): кадр без страниц — их состояние
    // сохраняется, в следующем кадре восстанавливается в другом контейнере (запись не может быть в двух местах сразу)
    var containerIsWide by remember { mutableStateOf(isWide) }
    LaunchedEffect(isWide) {
        if (containerIsWide == isWide) return@LaunchedEffect
        withFrameNanos {}
        containerIsWide = isWide
    }

    if (containerIsWide != isWide) return

    val layers = pageLayers(shown, isWide, isFullScreen)
    val readLayers = {
        pageLayers(currentShownEntries(stack.entries.value, currentIsWide), currentIsWide, isFullScreen)
    }
    val window = PageWindow(
        stack = stack,
        entryState = entryState,
        isWide = isWide,
        windowInsets = windowInsets,
        imeInset = imeInset,
        opensWithActivity = opensWithActivity,
        isFullScreen = isFullScreen,
        back = { if (currentHasBack) stack.back() else currentOnClose() },
        close = { currentOnClose() },
    )
    PageLayer(
        window = window,
        entries = layers.sheet,
        topId = layers.sheetTopId,
        readTopId = { readLayers().sheetTopId },
        isSheet = true,
        isHidden = layers.isSheetHidden,
    )
    PageLayer(
        window = window,
        entries = layers.window,
        topId = layers.windowTopId,
        readTopId = { readLayers().windowTopId },
        isSheet = false,
        isScrimBelow = layers.isSheetHidden,
        anchor = anchor,
        isUnprompted = isUnprompted,
    )
}

// Общее у слоёв окна. back и close — всё окно, а не слой: из вопроса над панелью «Назад» ведёт к ней
private class PageWindow(
    val stack: MftlrsPageStack,
    val entryState: PageEntryState,
    val isWide: Boolean,
    val windowInsets: Insets, // px
    val imeInset: Int, // px
    val opensWithActivity: Boolean,
    val isFullScreen: Boolean,
    val back: () -> Unit,
    val close: () -> Unit,
)

// Слой окна (PageLayers) со своей сменой страниц, появлением и уходом: панель снизу (isSheet; у isFullScreen на её
// месте — весь экран), диалог или окно у anchor.
// entries пустой — слой закрыт. topId — страница, с которой можно работать: null — слой закрыт или под диалогом;
// readTopId — то же прямо сейчас, по стеку, а не по кадру (PagePressGuard). isHidden — панель ушла под диалог, но
// затемнение держит она: у диалога над ней (isScrimBelow) своего нет
@Composable
private fun PageLayer(
    window: PageWindow,
    entries: List<MftlrsPageEntry>,
    topId: Long?,
    readTopId: () -> Long?,
    isSheet: Boolean,
    isHidden: Boolean = false,
    isScrimBelow: Boolean = false,
    anchor: MftlrsPageAnchor? = null,
    isUnprompted: Boolean = false,
) {
    val transitions = remember { PageTransitions() }
    val top = entries.lastOrNull()
    val hasBack = entries.size > 1
    val transition = remember(top, hasBack) { transitions.next(top, hasBack) }

    LaunchedEffect(transition) { transition?.run() }

    val currentReadTopId by rememberUpdatedState(readTopId)
    val pressGuard = remember { PagePressGuard(topId = { currentReadTopId() }) }
    LaunchedEffect(topId) {
        awaitPageDialogDrawn() // первые кадры долгие: время — с тех пор, как страницу видно
        pressGuard.onShown(topId, SystemClock.uptimeMillis())
    }

    if (transition == null) return

    val visible = top != null && !isHidden
    val back = window.back
    val close = window.close
    // Уходящий диалог затемнение не меняет: чьё оно, решено, пока он стоял
    val dialogScrim = remember { DialogScrim() }
    if (visible) dialogScrim.isBelow = isScrimBelow
    val scrimAlpha = if (dialogScrim.isBelow) 0f else pageScrimAlpha(transition)
    val windowInsets = window.windowInsets
    val layerInsets = Insets.of(
        windowInsets.left, windowInsets.top, windowInsets.right, maxOf(windowInsets.bottom, window.imeInset),
    )
    // Низ панели снизу и всего экрана: они до низа экрана, место под панелью навигации и клавиатурой отступает каждая
    // страница
    val sheetBottomInsets = with(LocalDensity.current) {
        PageBottomInsets(total = layerInsets.bottom.toDp(), navigation = windowInsets.bottom.toDp())
    }
    val content = @Composable { frame: PageFrame ->
        PageStackContent(
            stack = window.stack,
            transition = transition,
            entryState = window.entryState,
            topId = topId,
            isWide = window.isWide,
            frame = frame,
            bottomInsets = if (frame.isWindow) PageBottomInsets.NONE else sheetBottomInsets,
            back = back,
            close = close,
        )
    }
    // Тап мимо и свайп вниз — по верхней странице (MftlrsPage.isDismissibleOutside); в диалоге и окне у кнопки вопрос
    // поверх другой страницы тапом мимо закрывается сам, а не всё окно (MftlrsPage.isBackOnOutsideTap)
    val isDismissible = top?.page?.isDismissibleOutside ?: true
    val dismiss = if (isDismissible) close else ({})
    val outsideTap = if (isDismissible && top?.page?.isBackOnOutsideTap == true) back else dismiss
    when {
        isSheet && window.isFullScreen ->
            PageScreen(hasBack = hasBack, pressGuard = pressGuard, onBack = back, windowInsets = layerInsets) {
                content(PageFrame.SCREEN)
            }
        isSheet ->
            PageSheet(
                visible = visible,
                isHidden = isHidden,
                awaitsDrawn = window.opensWithActivity,
                isDismissible = isDismissible,
                isDraggedByContent = top?.page?.isSheetDraggedByContent ?: true,
                pressGuard = pressGuard,
                onDismissRequest = dismiss,
                onBack = back,
                windowInsets = layerInsets,
                scrimAlpha = scrimAlpha,
            ) {
                content(PageFrame.SHEET)
            }
        anchor != null ->
            PagePopover(
                visible = visible,
                anchor = anchor,
                windowInsets = layerInsets,
                pressGuard = pressGuard,
                onDismissRequest = outsideTap,
                onBack = back,
            ) {
                content(PageFrame.POPOVER)
            }
        else ->
            PageDialog(
                visible = visible,
                isUnprompted = isUnprompted,
                awaitsDrawn = isUnprompted || window.opensWithActivity,
                scrimAlpha = scrimAlpha,
                pressGuard = pressGuard,
                onDismissRequest = outsideTap,
                onBack = back,
            ) {
                content(PageFrame.DIALOG)
            }
    }
}

private class DialogScrim {
    var isBelow = false // затемнение — у панели под диалогом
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
    topId: Long?, // null — слой закрывается или под диалогом
    isWide: Boolean,
    frame: PageFrame,
    bottomInsets: PageBottomInsets,
    back: () -> Unit,
    close: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val from = transition.from?.takeIf { transition.isRunning }
    val toHeader = headerState(transition.to, frame)
    val fromHeader = from?.let { headerState(it, frame) }

    // Сразу, а не после анимации: поле уходящей страницы не держит клавиатуру. Новая страница с полем просит фокус
    // кадром позже
    LaunchedEffect(topId) {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    PageLayout(
        transition = transition,
        growth = frame.growth,
        hasPageWidth = frame.isWindow,
        isWide = isWide,
        topArea = { side -> topArea(if (side === from) fromHeader!! else toHeader, frame) },
        header = {
            PageHeader(
                from = fromHeader,
                to = toHeader,
                fraction = { transition.fraction },
                onBack = { if (stack.top?.id == transition.to.entry.id) back() },
                onClose = close,
            )
        },
        page = { side ->
            entryState.Provide(side.entry) {
                PageBody(
                    stack = stack,
                    entry = side.entry,
                    isWide = isWide,
                    frame = frame,
                    bottomInsets = bottomInsets,
                    back = back,
                    close = close,
                )
            }
        },
        // Окно диалога и слои панели и окна у кнопки — вне FileListScreen: id из testTag страниц — со своим флагом
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    )
}

// «✕» — у окон, которые не закрыть свайпом: диалог и окно у кнопки. На весь экран «←» есть и у первой страницы —
// закрывает Activity
@Composable
private fun headerState(side: PageSide, frame: PageFrame): PageHeaderState {
    val page = side.entry.page
    val title = page.title()
    return PageHeaderState(
        title = title,
        hasBack = side.hasBack || frame == PageFrame.SCREEN,
        hasClose = frame.isWindow && title != null && !side.hasBack && !page.hasCancel,
    )
}

// Место над страницей: шапка с отступом под ней; без шапки — ручка панели (она вне раскладки) или отступ окна
internal fun topArea(header: PageHeaderState, frame: PageFrame): Dp =
    when {
        header.isShown ->
            (if (frame == PageFrame.SHEET) 0.dp else HEADER_TOP_PADDING) + PAGE_HEADER_HEIGHT + PAGE_HEADER_GAP
        else ->
            when (frame) {
                PageFrame.SHEET, PageFrame.SCREEN -> 0.dp
                PageFrame.DIALOG -> DIALOG_TOP_PADDING
                PageFrame.POPOVER -> POPOVER_TOP_PADDING
            }
    }

// Под страницей CONTENT, в прокрутке
internal fun contentBottomPadding(frame: PageFrame): Dp =
    when (frame) {
        PageFrame.SHEET, PageFrame.SCREEN -> SHEET_BOTTOM_PADDING
        PageFrame.DIALOG -> DIALOG_BOTTOM_PADDING
        PageFrame.POPOVER -> POPOVER_BOTTOM_PADDING
    }

// Низ окна под системными панелями (панель снизу и весь экран; у диалога и окна у кнопки — нули): total — панель навигации или
// клавиатура, что выше; navigation — только панель навигации
@Immutable
internal class PageBottomInsets(val total: Dp, val navigation: Dp) {
    companion object {
        val NONE = PageBottomInsets(0.dp, 0.dp)
    }
}

// CONTENT — в прокрутке над панелью навигации и клавиатурой, с отступом снизу внутри неё. BOUNDED — так же, но без
// прокрутки: не выше места, прокручивается часть страницы. FULL — на всё место над
// клавиатурой; под панель навигации прокручивается сама страница (MftlrsPageScope.contentPadding)
@Composable
private fun PageBody(
    stack: MftlrsPageStack,
    entry: MftlrsPageEntry,
    isWide: Boolean,
    frame: PageFrame,
    bottomInsets: PageBottomInsets,
    back: () -> Unit,
    close: () -> Unit,
) {
    val page = entry.page
    val height = page.height(isWide)
    val currentBack by rememberUpdatedState(back)
    val currentClose by rememberUpdatedState(close)
    val contentPadding = when (height) {
        MftlrsPageHeight.CONTENT, MftlrsPageHeight.BOUNDED -> PaddingValues()
        MftlrsPageHeight.FULL -> PaddingValues(bottom = bottomInsets.navigation)
    }
    val currentContentPadding by rememberUpdatedState(contentPadding)
    val scope = remember(isWide, stack, entry.id) {
        PageScopeImpl(
            isWide = isWide,
            actions = PageActions(stack, entry.id, onBack = { currentBack() }, onClose = { currentClose() }),
            readContentPadding = { currentContentPadding },
        )
    }
    // Ключ — со своим префиксом: у страницы могут быть свои поля
    val scrollState = rememberMftlrsPageObject("container:scroll") { ScrollState(0) } // переживает переезд панель ↔ диалог
    val modifier = when (height) {
        MftlrsPageHeight.CONTENT ->
            Modifier
                .fillMaxWidth()
                .padding(bottom = bottomInsets.total)
                .verticalScroll(scrollState)
                .padding(bottom = contentBottomPadding(frame))
        MftlrsPageHeight.BOUNDED ->
            Modifier
                .fillMaxWidth()
                .padding(bottom = bottomInsets.total + contentBottomPadding(frame))
        MftlrsPageHeight.FULL ->
            Modifier
                .fillMaxSize()
                .padding(bottom = (bottomInsets.total - bottomInsets.navigation).coerceAtLeast(0.dp))
    }

    Column(modifier = modifier) {
        with(page) { scope.Content() }
    }
}

// Действия страницы записи entryId; back и close — окна, в котором она показана. Кнопку уходящей страницы могли
// нажать во время сдвига: она стек не трогает
private class PageActions(
    private val stack: MftlrsPageStack,
    private val entryId: Long,
    private val onBack: () -> Unit,
    private val onClose: () -> Unit,
) {
    val isOnTop: Boolean
        get() = stack.top?.id == entryId

    fun open(page: MftlrsPage) {
        if (isOnTop) stack.open(page)
    }

    fun back() {
        if (isOnTop) onBack()
    }

    fun backPast(page: MftlrsPage) {
        if (!isOnTop) return
        if (!stack.backPast(page)) onBack()
    }

    fun backWithResult(result: Any) {
        if (!isOnTop) return
        stack.putResultBelow(entryId, result)
        onBack()
    }

    fun close() {
        if (stack.entries.value.any { it.id == entryId }) onClose()
    }

    @Composable
    fun ResultEffect(onResult: (Any) -> Unit) {
        val results by stack.results.collectAsState()
        val result = results[entryId] ?: return
        val currentOnResult by rememberUpdatedState(onResult)
        LaunchedEffect(result) {
            stack.takeResult(entryId)
            currentOnResult(result)
        }
    }
}

// contentPadding — лямбда над State: меняется с клавиатурой и шириной, страница перерисуется сама
private class PageScopeImpl(
    override val isWide: Boolean,
    private val actions: PageActions,
    private val readContentPadding: () -> PaddingValues,
) : MftlrsPageScope {
    override val contentPadding: PaddingValues
        get() = readContentPadding()

    override val isOnTop: Boolean
        get() = actions.isOnTop

    override fun open(page: MftlrsPage) = actions.open(page)

    override fun back() = actions.back()

    override fun backPast(page: MftlrsPage) = actions.backPast(page)

    override fun backWithResult(result: Any) = actions.backWithResult(result)

    override fun close() = actions.close()

    @Composable
    override fun PageResultEffect(onResult: (Any) -> Unit) = actions.ResultEffect(onResult)
}
