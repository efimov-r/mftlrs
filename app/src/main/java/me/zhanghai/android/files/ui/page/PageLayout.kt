/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

internal const val PAGE_TRANSITION_MILLIS = 300

// Панель снизу и страница на весь экран не шире; BottomSheetDefaults.SheetMaxWidth
internal val PAGE_MAX_WIDTH = 640.dp

private const val HEADER_ID = "header"

// Страница на экране: запись и есть ли под ней другая в этом же контейнере («←»)
@Immutable
internal class PageSide(val entry: MftlrsPageEntry, val hasBack: Boolean)

// Смена страниц: from уезжает, to приезжает. Доля перехода fraction (0..1) ведёт всё сразу: сдвиг, затухание, высоту
// окна и шапку. Анимируется доля, а не высота: высоты страниц считаются в каждом кадре от места, поэтому клавиатура
// меняет высоту сразу, без погони (gotchas.md, «Анимация высоты гонится за клавиатурой»). Без from — страница стоит
@Stable
internal class PageTransition(val from: PageSide?, val to: PageSide, val isForward: Boolean) {
    private val animatable = Animatable(if (from == null) 1f else 0f)

    val fraction: Float
        get() = animatable.value

    var isRunning by mutableStateOf(from != null)
        private set

    suspend fun run() {
        if (!isRunning) return

        animatable.animateTo(1f, tween(PAGE_TRANSITION_MILLIS, easing = FastOutSlowInEasing))
        isRunning = false
    }
}

// Последний переход стека: сменилась верхняя запись — следующий; окно закрывается — последний, с уходящей страницей.
// hasBack — есть ли под верхней страницей другая в этом же контейнере
internal class PageTransitions {
    private var last: PageTransition? = null
    private var isClosed = true

    fun next(top: MftlrsPageEntry?, hasBack: Boolean): PageTransition? {
        val last = last
        val next = when {
            top == null -> last
            last == null || isClosed -> PageTransition(null, PageSide(top, hasBack), isForward = true)
            last.to.entry.id == top.id && last.to.hasBack == hasBack -> last
            // Та же страница, но под ней теперь другое (корень стека переехал между панелью и окном) — без сдвига
            last.to.entry.id == top.id -> PageTransition(null, PageSide(top, hasBack), isForward = true)
            // Новые записи — с большим id: вперёд — уезжает влево
            else -> PageTransition(last.to, PageSide(top, hasBack), isForward = top.id > last.to.entry.id)
        }
        isClosed = top == null
        this.last = next
        return next
    }
}

// Куда растёт окно при смене высоты: панель снизу — вверх (страницы прижаты к низу), диалог — в обе стороны (по
// центру), окно у кнопки и весь экран — вниз (к верху)
internal enum class PageGrowth {
    UP,
    BOTH,
    DOWN,
}

// Раскладка окна: шапка сверху и под ней страницы. CONTENT меряется по содержимому, FULL — по месту; высота окна —
// между высотами двух страниц по доле перехода, растёт по growth. hasPageWidth — ширина у страницы (MftlrsPage.dialogWidth,
// не больше места): окно — между ширинами двух страниц, каждая меряется по своей и стоит по центру; иначе окно — всё
// место, страница — тоже, но не шире PAGE_MAX_WIDTH (весь экран в широком окне: шапка от края, страница по центру).
// topArea — место над страницей: шапка с отступом или отступ без шапки. isWide — для высоты страницы и предела ширины
@Composable
internal fun PageLayout(
    transition: PageTransition,
    growth: PageGrowth,
    hasPageWidth: Boolean,
    isWide: Boolean,
    topArea: (PageSide) -> Dp,
    header: @Composable () -> Unit,
    page: @Composable (PageSide) -> Unit,
    modifier: Modifier = Modifier,
) {
    val from = transition.from?.takeIf { transition.isRunning }
    val to = transition.to

    Layout(
        content = {
            // По порядку id: запись, сменившая роль (была to, стала from), остаётся той же композицией
            listOfNotNull(from, to).sortedBy { it.entry.id }.forEach { side ->
                key(side.entry.id) {
                    Box(modifier = Modifier.layoutId(side.entry.id)) { page(side) }
                }
            }
            Box(modifier = Modifier.layoutId(HEADER_ID)) { header() }
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val maxHeight = constraints.maxHeight
        val fraction = if (from == null) 1f else transition.fraction

        fun pageWidth(side: PageSide): Int =
            if (hasPageWidth) {
                val dialogWidth = side.entry.page.dialogWidth
                // Диалог в узком окне: кнопки столбцом
                (if (isWide) dialogWidth else minOf(dialogWidth, MFTLRS_QUESTION_DIALOG_WIDTH))
                    .roundToPx()
                    .coerceIn(constraints.minWidth, constraints.maxWidth)
            } else {
                minOf(constraints.maxWidth, PAGE_MAX_WIDTH.roundToPx())
            }

        fun measurePage(side: PageSide): Pair<Int, Placeable> {
            val top = topArea(side).roundToPx()
            val pageWidth = pageWidth(side)
            val pageHeight = (maxHeight - top).coerceAtLeast(0)
            val minHeight = if (side.entry.page.height(isWide) == MftlrsPageHeight.FULL) pageHeight else 0
            val placeable = measurables.byId(side.entry.id).measure(
                Constraints(minWidth = pageWidth, maxWidth = pageWidth, minHeight = minHeight, maxHeight = pageHeight),
            )
            return top to placeable
        }

        val (toTop, toPlaceable) = measurePage(to)
        val fromMeasured = from?.let { measurePage(it) }
        val width = if (hasPageWidth) {
            lerp(fromMeasured?.second?.width ?: toPlaceable.width, toPlaceable.width, fraction)
        } else {
            constraints.maxWidth
        }
        val top = lerp(fromMeasured?.first ?: toTop, toTop, fraction)
        val height = lerp(
            fromMeasured?.let { it.first + it.second.height } ?: (toTop + toPlaceable.height),
            toTop + toPlaceable.height,
            fraction,
        )
        val headerPlaceable = measurables.byId(HEADER_ID).measure(Constraints(minWidth = width, maxWidth = width))
        val sign = if (transition.isForward) 1 else -1

        layout(width, height) {
            fun placePage(placeable: Placeable, x: Float, alpha: Float) {
                val y = when (growth) {
                    PageGrowth.UP -> height - placeable.height
                    PageGrowth.BOTH -> top + (height - top - placeable.height) / 2
                    PageGrowth.DOWN -> top
                }
                val centerX = (width - placeable.width) / 2 // окно между ширинами двух страниц
                placeable.placeWithLayer(centerX + x.roundToInt(), y) { this.alpha = alpha }
            }

            fromMeasured?.let { placePage(it.second, -sign * width * fraction, 1f - fraction) }
            placePage(toPlaceable, sign * width * (1f - fraction), fraction)
            // Поверх страниц: страница при смене высоты может заходить под шапку. Строка шапки — над отступом
            headerPlaceable.place(0, top - headerPlaceable.height)
        }
    }
}

private fun List<Measurable>.byId(id: Any): Measurable = first { it.layoutId == id }
