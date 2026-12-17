/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.FileViewType

// Проявление медленное в начале (квадрат времени: к 100 мс — 11 %, к 200 — 44 %): быстрая папка сменит заготовки
// списком раньше, чем их станет видно (владелец, 2026-12-17)
private const val FADE_IN_MILLIS = 300

// Перелив: блик проходит от начала строк к концу за период; полуширина блика — доля ширины
private const val SHIMMER_PERIOD_NANOS = 1_500_000_000L
private const val SHIMMER_BAND_FRACTION = 0.35f

// Плотность заготовок — цвет текста темы с прозрачностью, близко к «массе» того, что встанет на их место: пиксели
// букв и значков, размазанные по полосе, темнят фон примерно так же (замер по снимкам Infinix, 2026-12-17: имя —
// 0,28 в светлой и 0,32 в тёмной, подпись — 0,22 и 0,24, значок — 0,19–0,26 и 0,24–0,42), чуть легче — заготовка не
// тяжелее строки. В тёмной теме текст на фоне весит больше. Блик светлее заготовок в обеих темах
private class SkeletonAlphas(val name: Float, val description: Float, val icon: Float, val highlight: Float)

private val LIGHT_ALPHAS = SkeletonAlphas(name = 0.24f, description = 0.19f, icon = 0.2f, highlight = 0.5f)
private val DARK_ALPHAS = SkeletonAlphas(name = 0.27f, description = 0.2f, icon = 0.24f, highlight = 1.5f)

// Ширина полос — в dp, как у обычных имён и подписей (не доля строки: в широком окне имена не длиннее), постоянным
// узором — похоже на список, а не на таблицу; не шире места под текст
private val NAME_WIDTHS = floatArrayOf(128f, 88f, 164f, 104f, 72f, 148f, 96f, 120f, 80f, 140f, 112f, 92f)
private val DESCRIPTION_WIDTHS = floatArrayOf(96f, 72f, 112f, 84f, 104f, 76f, 120f, 88f, 100f, 70f, 108f, 80f)
private val GRID_NAME_WIDTHS = floatArrayOf(64f, 48f, 80f, 56f, 72f, 44f, 76f, 52f)

// Геометрия — по снимкам настоящих строк и плиток (FileListItems.kt, Infinix, 2026-12-17). Строка 72 dp: значок —
// глиф 16 × 21 dp (у папки 21 × 16) с центром в (36, 36) — квадрат 18 dp; имя — буквы на 19–32 dp от верха строки,
// полоса — по середине их «массы»; подпись — 43–54 dp
private val ROW_HEIGHT = 72.dp
private val ICON_CENTER = 36.dp
private val ICON_SIZE = 18.dp
private val TEXT_START = 72.dp
private val TEXT_END = 16.dp
private val NAME_CENTER_Y = 26.dp
private val NAME_HEIGHT = 10.dp
private val DESCRIPTION_CENTER_Y = 48.5.dp
private val DESCRIPTION_HEIGHT = 8.5.dp

// Плитка: превью с рамкой outlineVariant 1 dp и скруглением 8 dp (как у файла), по центру — глиф 27 × 34 dp; под ним
// строка 56 dp: значок 18 dp с центром на 28 dp от края, имя (14 sp) — по центру плитки
private val GRID_EDGE = 16.dp
private val GRID_THUMBNAIL_CORNER = 8.dp
private val GRID_GLYPH_WIDTH = 24.dp
private val GRID_GLYPH_HEIGHT = 30.dp
private val GRID_NAME_ROW_HEIGHT = 56.dp
private val GRID_ICON_CENTER_X = 28.dp
private val GRID_NAME_SIDE = 52.dp // слева значок, справа место под него: имя по центру
private val GRID_NAME_HEIGHT = 8.5.dp
private val GRID_BOTTOM = 8.dp
private val BAR_CORNER = 3.dp
private val ICON_CORNER = 3.dp
private val GLYPH_CORNER = 4.dp
private val OUTLINE_WIDTH = 1.dp

private enum class SkeletonKind { ICON, NAME, DESCRIPTION, OUTLINE }

/**
 * Заготовки строк вместо списка, пока папка читается с нуля (владелец, 2026-12-17): на месте значков, имён и подписей,
 * сколько помещается по высоте; в сетке — плитки той же сетки. Размеры, места и плотность — как у настоящих строк и
 * плиток: переход к списку почти незаметен (владелец, 2026-12-17). Перелив — один блик на все, по часам кадров: у
 * соседа свайпа и у той же папки после перехода он идёт одной волной; рамка плитки — без перелива, как настоящая. Всё —
 * одной отрисовкой, кадр перелива только перерисовывает. [isFadeIn] — проявиться медленно ([FADE_IN_MILLIS]); заготовки
 * уже были на экране (сосед свайпа) — сразу целиком
 */
@Composable
internal fun FileListSkeleton(
    viewType: FileViewType,
    columnCount: Int,
    isFadeIn: Boolean,
    modifier: Modifier = Modifier,
) {
    val fade = remember { Animatable(if (isFadeIn) 0f else 1f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(FADE_IN_MILLIS, easing = { it * it })) }
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { phase.floatValue = (it % SHIMMER_PERIOD_NANOS).toFloat() / SHIMMER_PERIOD_NANOS }
        }
    }
    val colors = MaterialTheme.colorScheme
    val alphas = if (colors.surface.luminance() < 0.5f) DARK_ALPHAS else LIGHT_ALPHAS
    // Цвета блика — относительно самой плотной точки: прозрачность каждой заготовки умножает их при отрисовке
    val peak = maxOf(1f, alphas.highlight)
    val baseColor = colors.onSurface.copy(alpha = 1f / peak)
    val highlightColor = colors.onSurface.copy(alpha = alphas.highlight / peak)
    val outlineColor = colors.outlineVariant
    val description = stringResource(R.string.loading)
    Spacer(
        modifier = modifier
            .semantics { contentDescription = description }
            .graphicsLayer { alpha = fade.value }
            .drawWithCache {
                val isRtl = layoutDirection == LayoutDirection.Rtl
                val shapes = when (viewType) {
                    FileViewType.LIST -> listShapes(size)
                    FileViewType.GRID -> gridShapes(size, columnCount)
                }.map { if (isRtl) it.mirrored(size.width) else it }
                val band = size.width * SHIMMER_BAND_FRACTION
                val outline = Stroke(width = OUTLINE_WIDTH.toPx())
                onDrawBehind {
                    val travel = -band + (size.width + 2 * band) * phase.floatValue
                    val center = if (isRtl) size.width - travel else travel
                    val brush = Brush.horizontalGradient(
                        colors = listOf(baseColor, highlightColor, baseColor),
                        startX = center - band,
                        endX = center + band,
                    )
                    for (shape in shapes) {
                        val corner = CornerRadius(shape.corner)
                        if (shape.kind == SkeletonKind.OUTLINE) {
                            drawRoundRect(outlineColor, shape.rect.topLeft, shape.rect.size, corner, outline)
                            continue
                        }
                        val alpha = when (shape.kind) {
                            SkeletonKind.NAME -> alphas.name
                            SkeletonKind.DESCRIPTION -> alphas.description
                            else -> alphas.icon
                        } * peak
                        drawRoundRect(brush, shape.rect.topLeft, shape.rect.size, corner, alpha = alpha)
                    }
                }
            },
    )
}

private class SkeletonShape(val kind: SkeletonKind, val rect: Rect, val corner: Float) {
    fun mirrored(width: Float): SkeletonShape =
        SkeletonShape(kind, Rect(width - rect.right, rect.top, width - rect.left, rect.bottom), corner)
}

// Прямоугольник с центром в (centerX, centerY)
private fun Density.centered(
    kind: SkeletonKind,
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    corner: Dp,
): SkeletonShape =
    SkeletonShape(
        kind,
        Rect(centerX - width / 2, centerY - height / 2, centerX + width / 2, centerY + height / 2),
        corner.toPx(),
    )

// Полоса текста от left
private fun Density.bar(kind: SkeletonKind, left: Float, centerY: Float, width: Float, height: Float): SkeletonShape =
    SkeletonShape(kind, Rect(left, centerY - height / 2, left + width, centerY + height / 2), BAR_CORNER.toPx())

// Строки списка: значок, имя, подпись
private fun Density.listShapes(size: Size): List<SkeletonShape> {
    val shapes = mutableListOf<SkeletonShape>()
    val rowHeight = ROW_HEIGHT.toPx()
    val iconCenter = ICON_CENTER.toPx()
    val iconSize = ICON_SIZE.toPx()
    val textStart = TEXT_START.toPx()
    val textWidth = (size.width - textStart - TEXT_END.toPx()).coerceAtLeast(0f)
    var top = 0f
    var index = 0
    while (top < size.height) {
        shapes += centered(SkeletonKind.ICON, iconCenter, top + iconCenter, iconSize, iconSize, ICON_CORNER)
        val nameWidth = NAME_WIDTHS[index % NAME_WIDTHS.size].dp.toPx().coerceAtMost(textWidth)
        shapes += bar(SkeletonKind.NAME, textStart, top + NAME_CENTER_Y.toPx(), nameWidth, NAME_HEIGHT.toPx())
        val descriptionWidth =
            DESCRIPTION_WIDTHS[index % DESCRIPTION_WIDTHS.size].dp.toPx().coerceAtMost(textWidth)
        shapes += bar(
            SkeletonKind.DESCRIPTION, textStart, top + DESCRIPTION_CENTER_Y.toPx(), descriptionWidth,
            DESCRIPTION_HEIGHT.toPx(),
        )
        top += rowHeight
        index++
    }
    return shapes
}

// Плитки сетки: превью с рамкой и глифом, под ним значок и имя
private fun Density.gridShapes(size: Size, columnCount: Int): List<SkeletonShape> {
    val shapes = mutableListOf<SkeletonShape>()
    val tileWidth = size.width / columnCount
    val edge = GRID_EDGE.toPx()
    val thumbnailHeight = (tileWidth - 2 * edge) / GRID_THUMBNAIL_ASPECT_RATIO
    val nameRowHeight = GRID_NAME_ROW_HEIGHT.toPx()
    val tileHeight = edge + thumbnailHeight + nameRowHeight + GRID_BOTTOM.toPx()
    val nameSpace = (tileWidth - 2 * GRID_NAME_SIDE.toPx()).coerceAtLeast(0f)
    val iconSize = ICON_SIZE.toPx()
    val outlineInset = OUTLINE_WIDTH.toPx() / 2 // обводка — по середине линии, как у border внутри превью
    var top = 0f
    var index = 0
    while (top < size.height) {
        for (column in 0 until columnCount) {
            val left = column * tileWidth
            val thumbnail = Rect(left + edge, top + edge, left + tileWidth - edge, top + edge + thumbnailHeight)
            shapes += SkeletonShape(
                SkeletonKind.OUTLINE,
                thumbnail.deflate(outlineInset),
                GRID_THUMBNAIL_CORNER.toPx() - outlineInset,
            )
            shapes += centered(
                SkeletonKind.ICON, thumbnail.center.x, thumbnail.center.y, GRID_GLYPH_WIDTH.toPx(),
                GRID_GLYPH_HEIGHT.toPx(), GLYPH_CORNER,
            )
            val rowCenterY = thumbnail.bottom + nameRowHeight / 2
            shapes += centered(
                SkeletonKind.ICON, left + GRID_ICON_CENTER_X.toPx(), rowCenterY, iconSize, iconSize, ICON_CORNER,
            )
            val nameWidth = GRID_NAME_WIDTHS[index % GRID_NAME_WIDTHS.size].dp.toPx().coerceAtMost(nameSpace)
            shapes += centered(
                SkeletonKind.NAME, left + tileWidth / 2, rowCenterY, nameWidth, GRID_NAME_HEIGHT.toPx(), BAR_CORNER,
            )
            index++
        }
        top += tileHeight
    }
    return shapes
}
