/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import kotlin.math.abs
import kotlin.math.max

private val log = Logger("FolderTransition")

// Сдвиг экрана при смене папки — при настройке «Листание папок свайпом» (decisions.md, «Листание папок свайпом по
// крошкам»). Тап по крошке со списком в кэше — полный сдвиг: прежняя папка уезжает, новая въезжает с другой стороны
// (крошка правее — справа), дальняя крошка — как соседняя. Прежняя — второй список по её данным и прокрутке, только на
// время сдвига: снимков экрана нет. Открытие папки и «Назад» — короткий сдвиг новой папки на 30 dp с проявлением.
// Свайп вбок — к соседней крошке: папка едет за пальцем, рядом соседняя (из кэша, нет — загрузка); дальше порога или
// бросок — переход, иначе обратно; соседа нет — тянется с сопротивлением. Кто меняет папку, заранее говорит как (slide,
// expectShift, свайп); сдвиг начинается в том кадре, где содержимое уже другой папки (Content.directory), — без кадра
// новой папки на месте до начала

private const val SLIDE_MILLIS = 300
private const val SHIFT_MILLIS = 200
private val SHIFT_DISTANCE = 30.dp
private const val EXPECT_TIMEOUT_MILLIS = 1000L // папка так и не сменилась (открылся файл, ошибка) — без сдвига
private const val SWIPE_THRESHOLD = 0.4f // доля ширины: дальше — переход
// Гистерезис порога: за порогом назад — только на столько ниже него. Дрожь пальца у порога не включает вибрацию раз за
// разом и не меняет исход (владелец, 2026-12-15: попробовать 24 dp)
private val SWIPE_HYSTERESIS = 24.dp
private val SWIPE_FLING_VELOCITY = 600.dp // в секунду: бросок — переход или отмена, где бы ни был палец
private const val SWIPE_MAX_SLOPE = 0.58f // tg 30°: круче — прокрутка списка, а не свайп
private val SWIPE_EDGE = 24.dp // у краёв экрана — системный «Назад», если он уже
private const val RUBBER_RESISTANCE = 0.3f // соседа нет: экран идёт за пальцем на треть
private const val RUBBER_MAX = 1 / 3f // доля ширины

internal enum class FolderTransitionKind { SLIDE, SHIFT, DRAG }

// Папка не на экране: прежняя при полном сдвиге, соседняя при свайпе — что показать и где прокручено
internal class FolderTransitionOutgoing(val content: FileListUiState.Content, val scrollPosition: ScrollPosition)

// Соседняя крошка для свайпа: direction — 1 правее (вглубь), -1 левее (вверх)
internal class FolderSwipeTarget(val path: Path, val preview: FolderTransitionOutgoing)

@Stable
internal class FolderTransitionState(private val scope: CoroutineScope) {
    // Доля и сдвиг читаются при отрисовке: кадр сдвига перерисовывает слои, без перекомпоновки
    internal var kind by mutableStateOf<FolderTransitionKind?>(null)
        private set
    internal var direction = 1 // 1 — новая папка справа (вглубь), -1 — слева
        private set
    internal var progress by mutableFloatStateOf(1f)
        private set
    internal var outgoing by mutableStateOf<FolderTransitionOutgoing?>(null) // прежняя при полном сдвиге
        private set
    internal var preview by mutableStateOf<FolderTransitionOutgoing?>(null) // соседняя при свайпе
        private set
    internal var swipeTarget by mutableStateOf<Path?>(null) // её крошка: к ней едет полоска под крошками
        private set
    internal var rubber by mutableFloatStateOf(0f) // px: свайп без соседа
        private set
    // Крошка, к которой свайп уже довёл полоску: крошки при переходе к ней не переезжают второй раз. Отдельно от
    // swipeTarget: новая папка в списке может прийти раньше, чем крошки узнают о переходе. Снимают крошки
    internal var swipeArrival by mutableStateOf<Path?>(null)
        private set

    internal fun consumeSwipeArrival() {
        swipeArrival = null
    }
    internal var isHolding by mutableStateOf(false) // ждём новую папку: текущая скрыта, на месте прежняя или соседняя
        private set
    // Папка, к которой перешли свайпом: её заготовки строк уже на экране (сосед) — после перехода без проявления.
    // Читается в кадре, где папка сменилась; снимается следующей сменой папки
    internal var swipedDirectory: Path? = null
        private set

    private class Expected(val kind: FolderTransitionKind, val direction: Int, val from: Path?, val millis: Long)

    private var expected: Expected? = null
    private var shownDirectory: Path? = null
    private var run = 0 // отменённая анимация не убирает следующую
    private var job: Job? = null
    // Свайп за порогом: переход при отпускании без броска. Вперёд — на пороге, назад — на гистерезис ниже. Каждую смену
    // отмечает вибрация, исход решает этот же признак — вибрация и исход не расходятся
    private var isPastThreshold = false

    internal val isIdle: Boolean
        get() = kind == null

    // Открытие папки (1) и «Назад» (-1)
    fun expectShift(direction: Int) {
        log.d { "Ждём короткий сдвиг: ${if (direction > 0) "вглубь" else "вверх"}" }
        expected = Expected(FolderTransitionKind.SHIFT, direction, shownDirectory, SystemClock.uptimeMillis())
    }

    // Прежняя папка встаёт поверх на месте сразу, до перехода: кадр тапа строит её список, кадр новой папки — свой
    fun slide(direction: Int, outgoing: FolderTransitionOutgoing, navigate: () -> Unit) {
        log.d { "Полный сдвиг ${if (direction > 0) "вправо" else "влево"}: прежняя ${outgoing.content.directory.toLogString()}" }
        val current = ++run
        job?.cancel()
        clear()
        swipeArrival = null
        kind = FolderTransitionKind.SLIDE
        this.direction = direction
        progress = 0f
        this.outgoing = outgoing
        isHolding = true
        awaitDirectory(FolderTransitionKind.SLIDE, current)
        navigate()
    }

    internal fun startSwipe(direction: Int, target: FolderSwipeTarget?) {
        log.d { "Свайп: к ${target?.path?.toLogString() ?: "— (соседа нет)"}" }
        ++run
        job?.cancel()
        clear()
        swipeArrival = null
        kind = FolderTransitionKind.DRAG
        this.direction = direction
        progress = 0f
        preview = target?.preview
        swipeTarget = target?.path
        isPastThreshold = false
    }

    // reveal — px в сторону соседа, dx — px по экрану, hysteresis — px. true — палец перешёл порог: при отпускании без
    // броска теперь будет другое (вибрация)
    internal fun swipeBy(reveal: Float, dx: Float, width: Float, hysteresis: Float): Boolean {
        if (preview == null) {
            val max = width * RUBBER_MAX
            rubber = (rubber + dx * RUBBER_RESISTANCE).coerceIn(-max, max)
            return false
        }
        progress = (progress + reveal / width).coerceIn(0f, 1f)
        val wasPast = isPastThreshold
        val threshold = if (wasPast) SWIPE_THRESHOLD - hysteresis / width else SWIPE_THRESHOLD
        isPastThreshold = progress > threshold
        if (isPastThreshold == wasPast) return false
        log.d { "Свайп на ${(progress * 100).toInt()} %: ${if (isPastThreshold) "за порогом" else "назад за порог"}" }
        return true
    }

    // revealVelocity — px/с в сторону соседа. true — бросок решил не так, как сказала последняя вибрация (переход с
    // коротким ходом, отмена за порогом): вибрация и при отпускании
    internal fun endSwipe(revealVelocity: Float, flingVelocity: Float, navigate: (Path) -> Unit): Boolean {
        val target = swipeTarget
        val isCommit = preview != null && target != null &&
            (revealVelocity > flingVelocity || isPastThreshold && revealVelocity > -flingVelocity)
        log.d { "Свайп отпущен на ${(progress * 100).toInt()} %: ${if (isCommit) "переход" else "обратно"}" }
        val current = ++run
        job?.cancel()
        job = scope.launch {
            if (isCommit) {
                val millis = max(120, ((1f - progress) * SLIDE_MILLIS).toInt())
                animate(progress, 1f, animationSpec = tween(millis)) { value, _ -> progress = value }
                isHolding = true
                swipeArrival = target
                swipedDirectory = target
                awaitDirectory(FolderTransitionKind.DRAG, current)
                navigate(target)
            } else {
                if (preview != null) {
                    val millis = max(120, (progress * SLIDE_MILLIS).toInt())
                    animate(progress, 0f, animationSpec = tween(millis)) { value, _ -> progress = value }
                } else {
                    animate(rubber, 0f, animationSpec = spring()) { value, _ -> rubber = value }
                }
                if (run == current) clear()
            }
        }
        return isCommit != isPastThreshold
    }

    // Папка так и не сменилась за секунду — всё на место
    private fun awaitDirectory(kind: FolderTransitionKind, current: Int) {
        val expectation = Expected(kind, direction, shownDirectory, SystemClock.uptimeMillis())
        expected = expectation
        job = scope.launch {
            delay(EXPECT_TIMEOUT_MILLIS)
            if (run == current && expected === expectation) {
                log.d { "Папка не сменилась за $EXPECT_TIMEOUT_MILLIS мс — сдвиг отменён" }
                expected = null
                swipeArrival = null
                clear()
            }
        }
    }

    // Из SideEffect: кадр с новой папкой ещё не нарисован — доля 0 (или конец свайпа) успевает к нему
    internal fun onDirectory(directory: Path?) {
        if (directory == shownDirectory) return
        if (directory != swipedDirectory) swipedDirectory = null
        val previous = shownDirectory
        shownDirectory = directory
        val expectation = expected
        expected = null
        val skipReason = when {
            expectation == null -> "сдвига не ждали"
            previous == null -> "первая папка"
            expectation.from != previous -> "ждали от другой папки"
            SystemClock.uptimeMillis() - expectation.millis > EXPECT_TIMEOUT_MILLIS -> "ожидание устарело"
            expectation.kind == FolderTransitionKind.DRAG -> "свайп довёл соседнюю"
            else -> null
        }
        if (expectation == null || skipReason != null) {
            log.d { "Новая папка в кадре: ${directory.toLogString()}, без сдвига — $skipReason" }
            // Свайп уже довёл соседнюю на место: новая папка встаёт под неё в этом же кадре
            ++run
            job?.cancel()
            clear()
            return
        }
        log.d { "Новая папка в кадре: ${directory.toLogString()}, сдвиг ${expectation.kind.name.lowercase()}" }
        start(expectation)
    }

    private fun start(expectation: Expected) {
        val current = ++run
        job?.cancel()
        kind = expectation.kind
        direction = expectation.direction
        progress = 0f
        isHolding = false
        if (expectation.kind == FolderTransitionKind.SHIFT) outgoing = null
        val millis = if (expectation.kind == FolderTransitionKind.SLIDE) SLIDE_MILLIS else SHIFT_MILLIS
        job = scope.launch {
            try {
                animate(0f, 1f, animationSpec = tween(millis)) { value, _ -> progress = value }
            } finally {
                if (run == current) {
                    log.d { "Сдвиг закончен" }
                    clear()
                }
            }
        }
    }

    private fun clear() {
        kind = null
        progress = 1f
        outgoing = null
        preview = null
        swipeTarget = null
        rubber = 0f
        isHolding = false
    }
}

@Composable
internal fun rememberFolderTransitionState(): FolderTransitionState {
    val scope = rememberCoroutineScope()
    return remember(scope) { FolderTransitionState(scope) }
}

// Содержимое экрана (список) со сдвигом; list — список по данным и своей прокрутке, isOnScreen — его папка уже видна
// (сосед свайпа, прежняя при полном сдвиге, папка после свайпа к ней): заготовки строк — без проявления. Выключено —
// список как есть. swipeTarget — соседняя крошка (1 — правее, -1 — левее), null — нет; isSwipeEnabled — свайп сейчас
// можно (не в режиме выбора, не в поиске). Обрезано по своей области: в широком окне не заезжает на панель мест
@Composable
internal fun FileListFolderTransition(
    state: FolderTransitionState,
    content: FileListUiState.Content,
    gridState: LazyGridState,
    isEnabled: Boolean,
    isSwipeEnabled: Boolean,
    swipeTarget: (direction: Int) -> FolderSwipeTarget?,
    onSwipeNavigate: (Path) -> Unit,
    list: @Composable (content: FileListUiState.Content, gridState: LazyGridState, isOnScreen: Boolean) -> Unit,
) {
    SideEffect { state.onDirectory(content.directory) }
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .then(
                if (isEnabled) {
                    Modifier.folderSwipe(state, sign, isSwipeEnabled, swipeTarget, onSwipeNavigate)
                } else {
                    Modifier
                },
            ),
    ) {
        val currentModifier = if (isEnabled) {
            Modifier.graphicsLayer {
                val fraction = 1f - state.progress
                // Прозрачность — без отдельного буфера: строки не перекрываются
                compositingStrategy = CompositingStrategy.ModulateAlpha
                when (state.kind) {
                    FolderTransitionKind.SLIDE -> {
                        translationX = sign * state.direction * size.width * fraction
                        alpha = if (state.isHolding) 0f else 1f
                    }
                    FolderTransitionKind.SHIFT -> {
                        translationX = sign * state.direction * SHIFT_DISTANCE.toPx() * fraction
                        alpha = state.progress
                    }
                    // Текущая уезжает, соседняя приезжает; без соседа — за пальцем с сопротивлением
                    FolderTransitionKind.DRAG -> {
                        translationX = -sign * state.direction * size.width * state.progress + state.rubber
                        alpha = if (state.isHolding) 0f else 1f
                    }
                    null -> {
                        translationX = 0f
                        alpha = 1f
                    }
                }
            }
        } else {
            Modifier
        }
        val isSwiped = isEnabled && content.directory != null && content.directory == state.swipedDirectory
        Box(modifier = Modifier.fillMaxSize().then(currentModifier)) { list(content, gridState, isSwiped) }

        val other = if (isEnabled) state.outgoing ?: state.preview else null
        if (other != null) {
            val otherGridState = remember(other) {
                LazyGridState(other.scrollPosition.index, other.scrollPosition.offset)
            }
            val isPreview = other === state.preview
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = if (isPreview) {
                            sign * state.direction * size.width * (1f - state.progress)
                        } else {
                            -sign * state.direction * size.width * state.progress
                        }
                        // Переход кончился (clear) в этом кадре, а слой уберёт только следующая перекомпоновка: сосед
                        // на месте текущей не рисуется дважды — полупрозрачные заготовки строк дали бы кадр темнее
                        alpha = if (state.kind == null) 0f else 1f
                    }
                    // Только картинка: касания не доходят ни до неё, ни сквозь неё; TalkBack её не видит
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                    .clearAndSetSemantics {},
            ) {
                list(other.content, otherGridState, true)
            }
        }
    }
}

// Свайп вбок по списку. Пока не ясно, свайп ли это, касание — и списку (прокрутка, тап, долгое нажатие); ясно — дальше
// касание только свайпу, строки и список его не получают. Не свайп: палец круче 30°, простоял дольше долгого нажатия
// (меню элемента, ручка полосы прокрутки), мышь, полоса системного «Назад» у края экрана
private fun Modifier.folderSwipe(
    state: FolderTransitionState,
    sign: Int,
    isSwipeEnabled: Boolean,
    swipeTarget: (direction: Int) -> FolderSwipeTarget?,
    onSwipeNavigate: (Path) -> Unit,
): Modifier = composed {
    val isEnabled by rememberUpdatedState(isSwipeEnabled)
    val target by rememberUpdatedState(swipeTarget)
    val navigate by rememberUpdatedState(onSwipeNavigate)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val gestureInsets = WindowInsets.systemGestures
    val minEdge = with(density) { SWIPE_EDGE.toPx() }
    val edgeStart = max(gestureInsets.getLeft(density, layoutDirection).toFloat(), minEdge)
    val edgeEnd = max(gestureInsets.getRight(density, layoutDirection).toFloat(), minEdge)
    val flingVelocity = with(density) { SWIPE_FLING_VELOCITY.toPx() }
    val hysteresis = with(density) { SWIPE_HYSTERESIS.toPx() }
    // Левый край области и ширина окна, px: для полос системного «Назад»
    val bounds = remember { floatArrayOf(0f, 0f) }

    onGloballyPositioned {
        bounds[0] = it.positionInWindow().x
        bounds[1] = it.findRootCoordinates().size.width.toFloat()
    }
        .pointerInput(sign, edgeStart, edgeEnd, flingVelocity, hysteresis, touchSlop) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val windowX = bounds[0] + down.position.x
                if (!isEnabled || !state.isIdle || down.type == PointerType.Mouse ||
                    windowX < edgeStart || windowX > bounds[1] - edgeEnd) {
                    return@awaitEachGesture
                }

                // Решаем раньше списка (проход Initial): и пока он едет по инерции — тогда касание он берёт сразу, без
                // порога, и свайп иначе не распознался бы (владелец, 2026-12-13). Палец простоял дольше долгого
                // нажатия, не уйдя вбок, — не свайп: дальше меню элемента или ручка полосы прокрутки
                val longPressMillis = viewConfiguration.longPressTimeoutMillis
                var totalX = 0f
                var totalY = 0f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (!change.pressed || event.changes.size > 1) return@awaitEachGesture
                    // Забрал кто-то выше списка
                    if (change.isConsumed && !change.changedToDownIgnoreConsumed()) return@awaitEachGesture
                    if (change.uptimeMillis - down.uptimeMillis > longPressMillis) return@awaitEachGesture
                    val delta = change.positionChangeIgnoreConsumed()
                    totalX += delta.x
                    totalY += delta.y
                    if (abs(totalX) > touchSlop && abs(totalY) < abs(totalX) * SWIPE_MAX_SLOPE) {
                        change.consume()
                        break
                    }
                    if (abs(totalY) > touchSlop) return@awaitEachGesture
                }

                // Палец к концу строки (вправо при письме слева направо) — открывается крошка левее
                val direction = if (totalX * sign > 0) -1 else 1
                state.startSwipe(direction, target(direction))
                val width = size.width.toFloat()
                val velocityTracker = VelocityTracker()
                var isEnded = false
                // Вибрация — каждый раз, когда меняется исход отпускания: палец перешёл порог (туда или обратно) или
                // бросок решил иначе, чем палец (владелец, 2026-12-15)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        velocityTracker.addPointerInputChange(change)
                        // Сдвиг — до consume(): после него positionChange() — ноль
                        val dx = change.positionChangeIgnoreConsumed().x
                        event.changes.forEach { it.consume() }
                        if (!change.pressed) break
                        val reveal = -dx * sign * direction
                        if (state.swipeBy(reveal = reveal, dx = dx, width = width, hysteresis = hysteresis)) {
                            haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        }
                    }
                    val velocityX = velocityTracker.calculateVelocity().x
                    val isFlingChanged = state.endSwipe(-velocityX * sign * direction, flingVelocity) { navigate(it) }
                    isEnded = true
                    if (isFlingChanged) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                } finally {
                    // Касание забрала система (жест «Назад», уведомление) — обратно на место, без вибрации
                    if (!isEnded) state.endSwipe(-flingVelocity * 2, flingVelocity) {}
                }
            }
        }
}
