/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.core.graphics.Insets
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.ui.page.isMftlrsWideWindow
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_FLOATING
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_LIFTED
import me.zhanghai.android.files.ui.theme.MFTLRS_POPUP_MARGIN
import me.zhanghai.android.files.ui.theme.MFTLRS_SCRIM_ALPHA
import kotlin.math.roundToInt

// Контекстное меню как в iOS: долгое нажатие пальцем — элемент сжимается под пальцем, на пороге поднимается над
// затемнённым экраном, из него раскрывается меню; в широком окне элемент поднимается на месте, меню — у места нажатия,
// как в Windows. Мышью — ни сжатия, ни подъёма: меню у курсора, одно на экран (showMenuAtPress). Слой — в окне экрана
// (MftlrsContextMenuHost вокруг экрана), не своё окно; на экране во время подъёма элемента нет: он рисует себя в снимок
// слоя (GraphicsLayer — команды рисования, не картинка)

private const val PRESS_SCALE = 0.95f
private const val MIN_TILE_SCALE = 0.6f // плитка уменьшается до этой доли, чтобы меню влезло под неё
private const val PRESS_START_MILLIS = 150 // сжатие — через столько после касания: тап и прокрутка его не начинают
private const val LIFT_DAMPING_RATIO = 0.6f // подъём с небольшим перелётом
private const val MENU_DAMPING_RATIO = 0.8f
private const val MENU_HIDDEN_SCALE = 0.5f
private const val HIDE_DURATION_MILLIS = 200
private const val MENU_HIDE_DURATION_MILLIS = 120
private const val CARD_FADE_FACTOR = 3f // фон поднятого элемента непрозрачен уже на трети подъёма

private val GAP = 8.dp // между элементом и меню
private val MENU_MIN_HEIGHT = 144.dp // три пункта; меньше не сжимается — наезжает на элемент
private val MENU_VERTICAL_PADDING = 8.dp

// Что поднимается: вид поднятого и место меню в узком окне. Форма поднятого у всех — shapes.medium
enum class MftlrsContextMenuSourceKind(
    internal val liftedInset: Dp, // поднятый уже элемента на столько с каждой стороны, отрицательный — шире
    internal val isMenuAtStart: Boolean, // меню от левого края; иначе — у края с той половины экрана, где нажали
    internal val minScale: Float, // уменьшается до этой доли, чтобы меню влезло под него; 1 — не уменьшается
) {
    ROW(8.dp, isMenuAtStart = true, minScale = 1f), // строка списка — карточка с отступами
    TILE((-4).dp, isMenuAtStart = false, minScale = MIN_TILE_SCALE), // плитка — чуть больше
    CHIP((-4).dp, isMenuAtStart = false, minScale = 1f), // крошка — чуть больше
}

// Слой меню для элементов внутри MftlrsContextMenuHost; null — слоя нет (превью): ни подъёма, ни общего меню у курсора
val LocalMftlrsContextMenu = staticCompositionLocalOf<MftlrsContextMenuState?> { null }

// Слой контекстного меню вокруг экрана: затемнение, поднятый элемент и меню — поверх content. Окна-страницы
// (MftlrsPageContainer) ставить после него: открытое из меню окно — над уходящим меню
@Composable
fun MftlrsContextMenuHost(
    windowInsets: Insets, // px, системные панели
    imeInset: Int, // px, клавиатура снизу окна вместе с панелью навигации
    content: @Composable () -> Unit,
) {
    val layer = rememberGraphicsLayer()
    val state = remember(layer) { MftlrsContextMenuState(layer) }
    val isWide = LocalConfiguration.current.isMftlrsWideWindow

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPlaced { state.coordinates = it },
    ) {
        CompositionLocalProvider(LocalMftlrsContextMenu provides state, content = content)
        // Меню у места нажатия без подъёма (мышь) — одно на экран, а не у каждого элемента. Пункты остаются, пока меню
        // уходит: закрывающееся не пустеет
        state.dropdown?.let { dropdown ->
            Box(modifier = Modifier.offset { dropdown.anchor.round() }) {
                MftlrsDropdownMenu(
                    expanded = state.isDropdownExpanded,
                    onDismissRequest = { state.dismissDropdown() },
                ) {
                    dropdown.content(this) { state.dismissDropdown() }
                }
            }
        }
        state.request?.let { request ->
            ContextMenuOverlay(
                state = state,
                request = request,
                isWide = isWide,
                insets = Insets.of(
                    windowInsets.left,
                    windowInsets.top,
                    windowInsets.right,
                    maxOf(windowInsets.bottom, imeInset),
                ),
            )
        }
    }
}

// Что поднято и какое меню. Снимок элемента — один на слой: пока элемент поднят, он рисует себя сюда, а не на экран
@Stable
class MftlrsContextMenuState internal constructor(internal val layer: GraphicsLayer) {
    internal var coordinates: LayoutCoordinates? = null

    internal var request by mutableStateOf<ContextMenuRequest?>(null)
        private set

    internal var dropdown by mutableStateOf<DropdownRequest?>(null)
        private set
    internal var isDropdownExpanded by mutableStateOf(false)
        private set

    internal fun showDropdown(
        source: MftlrsContextMenuSource,
        pressPosition: Offset,
        content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    ): Boolean {
        val bounds = source.boundsIn(coordinates) ?: return false
        dropdown = DropdownRequest(bounds.topLeft + pressPosition, content)
        isDropdownExpanded = true
        return true
    }

    internal fun dismissDropdown() {
        isDropdownExpanded = false
    }

    internal fun open(
        source: MftlrsContextMenuSource,
        pressPosition: Offset,
        kind: MftlrsContextMenuSourceKind,
        content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    ): Boolean {
        val bounds = source.boundsIn(coordinates) ?: return false
        request?.let { finish(it) } // прежнее меню ещё уходит — убрать сразу
        request = ContextMenuRequest(
            source = source,
            bounds = bounds,
            press = bounds.topLeft + pressPosition,
            startScale = source.pressScale.value,
            kind = kind,
            content = content,
        )
        source.isLifted = true
        return true
    }

    internal fun dismiss() {
        val request = request ?: return
        if (!request.isVisible) return
        request.source.boundsIn(coordinates)?.let { request.bounds = it } // список обновился — опускается на новое место
        request.startScale = 1f // опускается уже не сжатым
        request.isVisible = false
    }

    internal fun finish(request: ContextMenuRequest) {
        request.source.isLifted = false
        if (this.request === request) this.request = null
    }
}

internal class ContextMenuRequest(
    val source: MftlrsContextMenuSource,
    bounds: Rect, // элемент в координатах слоя, без масштаба
    val press: Offset, // где нажали, в координатах слоя: сторона меню, в широком окне — его место
    startScale: Float, // с какого масштаба поднимается и на какой опускается
    val kind: MftlrsContextMenuSourceKind,
    val content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var bounds by mutableStateOf(bounds)
    var startScale by mutableFloatStateOf(startScale)
    var isVisible by mutableStateOf(true) // false — уходит
}

internal class DropdownRequest(
    val anchor: Offset, // место нажатия в координатах слоя
    val content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
)

// Элемент, который поднимается долгим нажатием: rememberMftlrsContextMenuSource + Modifier.mftlrsContextMenuSource на
// нём, open — из onLongClick
@Stable
class MftlrsContextMenuSource internal constructor(
    internal val host: MftlrsContextMenuState?,
    private val haptic: HapticFeedback,
) {
    internal val pressScale = Animatable(1f)
    internal var coordinates: LayoutCoordinates? = null

    // Последнее нажатие — мышью (и тачпадом): без сжатия, подъёма и вибрации
    var isMousePress = false
        internal set

    // Где было последнее нажатие, в координатах элемента — для open
    var pressPosition = Offset.Zero
        internal set

    // Поднят: на экране не рисуется, пальцем список не прокрутить
    var isLifted by mutableStateOf(false)
        internal set

    internal val liftedLayer: GraphicsLayer?
        get() = if (isLifted) host?.layer else null

    // Поднять элемент и открыть меню (pressPosition — в координатах элемента). false — слоя нет или нажали мышью:
    // элемент показывает меню сам, у места нажатия
    fun open(
        pressPosition: Offset,
        kind: MftlrsContextMenuSourceKind,
        content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    ): Boolean {
        val host = host ?: return false
        if (isMousePress || !host.open(this, pressPosition, kind, content)) return false
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    // Меню у места последнего нажатия, без подъёма и вибрации: мышь, правая кнопка. false — слоя нет (превью)
    fun showMenuAtPress(content: @Composable ColumnScope.(close: () -> Unit) -> Unit): Boolean =
        host?.showDropdown(this, pressPosition, content) ?: false

    internal fun boundsIn(container: LayoutCoordinates?): Rect? {
        val coordinates = coordinates?.takeIf { it.isAttached } ?: return null
        val containerCoordinates = container?.takeIf { it.isAttached } ?: return null
        return Rect(containerCoordinates.localPositionOf(coordinates, Offset.Zero), coordinates.size.toSize())
    }
}

@Composable
fun rememberMftlrsContextMenuSource(): MftlrsContextMenuSource {
    val host = LocalMftlrsContextMenu.current
    val haptic = LocalHapticFeedback.current
    return remember(host, haptic) { MftlrsContextMenuSource(host, haptic) }
}

// Всё о нажатии элемента одним обработчиком (раньше раздельно: сжатие, место меню, правая кнопка): чем и где нажали (мышь
// или палец); палец держит — элемент плавно сжимается к порогу долгого нажатия, отпустил или повёл (прокрутка, свайп) —
// обратно; мышь не сжимает. Сжатие запускает сам обработчик, без корутины у каждого элемента. Правая кнопка —
// onSecondaryClick, до элемента нажатие не доходит. Поднятый рисует себя в снимок слоя, а не на экран, и, пока палец на
// нём, забирает движения — список не прокручивается. isEnabled false — без сжатия. Ставить до фона и combinedClickable
// элемента: в снимок попадают они и содержимое, нажатие видно раньше них. canPress false — нажатие не принимается целиком
// (защита от промаха): ни сжатия, ни меню, ни тапа элемента; прокрутка — как обычно
fun Modifier.mftlrsContextMenuSource(
    source: MftlrsContextMenuSource,
    isEnabled: Boolean = true,
    onSecondaryClick: (() -> Unit)? = null,
    canPress: ((down: PointerInputChange) -> Boolean)? = null,
): Modifier =
    this
        .onPlaced { source.coordinates = it }
        .pointerInput(source, isEnabled, onSecondaryClick, canPress) {
            val duration = (viewConfiguration.longPressTimeoutMillis - PRESS_START_MILLIS).toInt()
                .coerceAtLeast(PRESS_START_MILLIS)
            val touchSlop = viewConfiguration.touchSlop
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (canPress?.invoke(down) == false) {
                        down.consume() // combinedClickable элемента ждёт непоглощённое нажатие
                        return@awaitEachGesture
                    }
                    source.isMousePress = down.type == PointerType.Mouse
                    source.pressPosition = down.position
                    val isSecondary = onSecondaryClick != null && currentEvent.buttons.isSecondaryPressed
                    if (isSecondary) down.consume()
                    val canShrink = isEnabled && source.host != null && !source.isMousePress && !isSecondary
                    // Сжатие — после паузы: короткий тап и начало прокрутки элемент не сжимают
                    var shrink = if (canShrink) {
                        launch {
                            delay(PRESS_START_MILLIS.toLong())
                            source.pressScale.animateTo(PRESS_SCALE, tween(duration, easing = LinearOutSlowInEasing))
                        }
                    } else {
                        null
                    }
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        // Список или свайп забрали касание, палец ушёл дальше порога — обратно
                        if (shrink != null && !source.isLifted && (change == null || change.isConsumed ||
                                (change.position - down.position).getDistance() > touchSlop)
                        ) {
                            shrink.cancel()
                            shrink = null
                            launch { source.pressScale.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
                        }
                        if (isSecondary || source.isLifted) event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    if (shrink != null) {
                        shrink.cancel()
                        launch { source.pressScale.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
                    }
                    if (isSecondary) onSecondaryClick()
                }
            }
        }
        .graphicsLayer {
            val scale = source.pressScale.value
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            val layer = source.liftedLayer
            if (layer == null) {
                drawContent()
            } else {
                layer.record { this@drawWithContent.drawContent() }
            }
        }

// Затемнение, поднятый элемент и меню. Подъём — пружиной с перелётом, меню раскрывается из угла у элемента (в широком
// окне — из места нажатия); уход — без перелёта, элемент опускается на место. Тап мимо и «Назад» закрывают; пока уходит,
// касания мимо меню — экрану
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ContextMenuOverlay(
    state: MftlrsContextMenuState,
    request: ContextMenuRequest,
    isWide: Boolean, // элемент на месте, меню у места нажатия
    insets: Insets, // px: системные панели и клавиатура
) {
    val lift = remember(request) { Animatable(0f) }
    val menu = remember(request) { Animatable(0f) }
    val isVisible = request.isVisible

    LaunchedEffect(request, isVisible) {
        if (isVisible) {
            launch { menu.animateTo(1f, spring(dampingRatio = MENU_DAMPING_RATIO, stiffness = Spring.StiffnessMediumLow)) }
            lift.animateTo(1f, spring(dampingRatio = LIFT_DAMPING_RATIO, stiffness = Spring.StiffnessMediumLow))
        } else {
            launch { menu.animateTo(0f, tween(MENU_HIDE_DURATION_MILLIS, easing = FastOutSlowInEasing)) }
            lift.animateTo(0f, tween(HIDE_DURATION_MILLIS, easing = FastOutSlowInEasing))
            state.finish(request)
        }
    }

    // Появляется в композиции позже остальных — срабатывает первым
    BackHandler(enabled = isVisible) { state.dismiss() }

    val close = remember(state) { { state.dismiss() } }
    val scrimColor = MaterialTheme.colorScheme.scrim
    val cardColor = MaterialTheme.colorScheme.surfaceBright
    val menuShape = MFTLRS_MENU_SHAPE // как у всех меню
    val liftedShape = MaterialTheme.shapes.medium

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(scrimColor, alpha = MFTLRS_SCRIM_ALPHA * lift.value.coerceIn(0f, 1f)) }
                .then(if (isVisible) Modifier.dismissOnTouch { state.dismiss() } else Modifier),
        )
        Layout(
            content = {
                Box(
                    modifier = Modifier.drawBehind {
                        drawRect(cardColor, alpha = (lift.value * CARD_FADE_FACTOR).coerceIn(0f, 1f))
                        drawLayer(state.layer)
                    },
                )
                Surface(
                    modifier = Modifier
                        .testTag("contextMenu")
                        .then(if (isVisible) Modifier else Modifier.blockTouches()),
                    shape = menuShape,
                    color = MenuDefaults.containerColor,
                ) {
                    Column(
                        modifier = Modifier
                            .padding(vertical = MENU_VERTICAL_PADDING)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        request.content(this, close)
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val (cardMeasurable, menuMeasurable) = measurables
            val bounds = request.bounds
            val margin = MFTLRS_POPUP_MARGIN.roundToPx()
            val area = IntRect(
                left = insets.left + margin,
                top = insets.top + margin,
                right = constraints.maxWidth - insets.right - margin,
                bottom = constraints.maxHeight - insets.bottom - margin,
            )
            val menuWidth = MFTLRS_MENU_WIDTH.roundToPx().coerceAtMost(area.width.coerceAtLeast(0)) // как у всех меню
            val menuSize = IntSize(menuWidth, menuMeasurable.maxIntrinsicHeight(menuWidth))
            val kind = request.kind
            val liftedScale = if (bounds.width > 0f) (bounds.width - 2 * kind.liftedInset.toPx()) / bounds.width else 1f
            val placement = if (isWide) {
                placeContextMenuAtPress(area, bounds, liftedScale, menuSize, request.press)
            } else {
                placeContextMenu(
                    area = area,
                    source = bounds,
                    liftedScale = liftedScale,
                    minScale = kind.minScale,
                    menuSize = menuSize,
                    pressX = request.press.x,
                    isMenuAtStart = kind.isMenuAtStart,
                    gap = GAP.roundToPx(),
                    minMenuHeight = MENU_MIN_HEIGHT.roundToPx(),
                )
            }
            val placedScale = if (bounds.width > 0f) placement.lifted.width / bounds.width else 1f // и уменьшенный
            val card = cardMeasurable.measure(
                Constraints.fixed(bounds.width.roundToInt().coerceAtLeast(0), bounds.height.roundToInt().coerceAtLeast(0)),
            )
            val menuPlaceable = menuMeasurable.measure(
                Constraints.fixed(placement.menu.width.coerceAtLeast(0), placement.menu.height.coerceAtLeast(0)),
            )
            val translation = placement.lifted.center - bounds.center

            layout(constraints.maxWidth, constraints.maxHeight) {
                card.placeWithLayer(bounds.left.roundToInt(), bounds.top.roundToInt()) {
                    val progress = lift.value
                    val scale = lerp(request.startScale, placedScale, progress)
                    scaleX = scale
                    scaleY = scale
                    translationX = translation.x * progress
                    translationY = translation.y * progress
                    shadowElevation = MFTLRS_ELEVATION_LIFTED.toPx() * liftShadowFraction(progress)
                    shape = liftedShape
                    clip = true
                }
                menuPlaceable.placeWithLayer(placement.menu.left, placement.menu.top) {
                    val progress = menu.value
                    val scale = lerp(MENU_HIDDEN_SCALE, 1f, progress)
                    scaleX = scale
                    scaleY = scale
                    alpha = progress.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(placement.menuPivot.x, placement.menuPivot.y)
                    shadowElevation = MFTLRS_ELEVATION_FLOATING.toPx()
                    shape = menuShape
                    clip = true
                }
            }
        }
    }
}

// Тень поднятого — только когда фон карточки уже непрозрачен (lift ≥ 1 / CARD_FADE_FACTOR), дальше растёт до полной:
// сквозь полупрозрачный фон тень видна серой рамкой со светлой серединой — в первом кадре подъёма и в конце опускания
private fun liftShadowFraction(lift: Float): Float =
    ((lift * CARD_FADE_FACTOR - 1f) / (CARD_FADE_FACTOR - 1f)).coerceIn(0f, 1f)

// Любое касание мимо меню закрывает его, когда палец поднят (и после прокрутки); до экрана не доходит
private fun Modifier.dismissOnTouch(onDismiss: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown().consume()
            do {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            onDismiss()
        }
    }

// Уходящее меню не нажимается: второе нажатие сразу после выбора пункта не запустит другой
private fun Modifier.blockTouches(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
