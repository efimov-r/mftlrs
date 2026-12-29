/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.FileViewType
import me.zhanghai.android.files.ui.compose.SKELETON_BAR_CENTER_PER_LINE_HEIGHT
import me.zhanghai.android.files.ui.compose.SKELETON_BAR_CORNER
import me.zhanghai.android.files.ui.compose.SKELETON_BAR_HEIGHT_PER_FONT_SIZE
import me.zhanghai.android.files.ui.compose.SKELETON_SHIMMER_BAND_FRACTION
import me.zhanghai.android.files.ui.compose.rememberSkeletonFade
import me.zhanghai.android.files.ui.compose.rememberSkeletonPaint
import me.zhanghai.android.files.ui.compose.rememberSkeletonShimmerPhase
import me.zhanghai.android.files.ui.compose.skeletonShimmerCenter
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Вид (плотность, перелив, проявление) — общий у всех заготовок, ui/compose/MftlrsSkeleton.kt

// Ширина полос — в dp, как у обычных имён и подписей (не доля строки: в широком окне имена не длиннее), постоянным
// узором — похоже на список, а не на таблицу; не шире места под текст
private val NAME_WIDTHS = floatArrayOf(128f, 88f, 164f, 104f, 72f, 148f, 96f, 120f, 80f, 140f, 112f, 92f)
private val DESCRIPTION_WIDTHS = floatArrayOf(96f, 72f, 112f, 84f, 104f, 76f, 120f, 88f, 100f, 70f, 108f, 80f)
private val GRID_NAME_WIDTHS = floatArrayOf(160f, 136f, 164f, 84f, 158f, 144f, 72f, 150f)
private val GRID_DESCRIPTION_WIDTHS = floatArrayOf(88f, 80f, 94f, 76f, 90f, 84f, 78f, 92f)

// Геометрия — по снимкам настоящих строк и плиток (FileListItems.kt, Infinix, 2026-12-17). Строка 72 dp: значок —
// глиф 16 × 21 dp (у папки 21 × 16) по центру миниатюры 40 dp — квадрат 18 dp; имя — буквы на 19–32 dp от верха строки,
// полоса — по середине их «массы»; подпись — 43–54 dp
private val ROW_HEIGHT = 72.dp
private val ICON_CENTER_X = MFTLRS_SIDE_PADDING + 20.dp
private val ICON_CENTER_Y = 36.dp
private val ICON_SIZE = 18.dp
private val TEXT_START = MFTLRS_SIDE_PADDING + 56.dp
private val TEXT_END = MFTLRS_SIDE_PADDING
private val NAME_CENTER_Y = 26.dp
private val NAME_HEIGHT = 10.dp
private val DESCRIPTION_CENTER_Y = 48.5.dp
private val DESCRIPTION_HEIGHT = 8.5.dp

// Плитка: превью с рамкой outlineVariant 1 dp и скруглением 8 dp (как у файла), по центру — глиф 27 × 34 dp; под ним по
// центру имя и подпись. Отступы и высота строк — FileGridTileMetrics, те же, что у самой плитки
private val GRID_THUMBNAIL_CORNER = 8.dp
private val GRID_GLYPH_WIDTH = 24.dp
private val GRID_GLYPH_HEIGHT = 30.dp
private val ICON_CORNER = 3.dp
private val GLYPH_CORNER = 4.dp
private val OUTLINE_WIDTH = 1.dp

private enum class SkeletonKind { ICON, NAME, DESCRIPTION, OUTLINE }

/**
 * Заготовки строк вместо списка, пока папка читается с нуля (владелец, 2026-12-17): на месте значков, имён и подписей,
 * сколько помещается по высоте; в сетке — плитки той же сетки. Размеры, места и плотность — как у настоящих строк и
 * плиток: переход к списку почти незаметен (владелец, 2026-12-17). Перелив — один блик на все, по часам кадров: у
 * соседа свайпа и у той же папки после перехода он идёт одной волной; рамка плитки — без перелива, как настоящая. Всё —
 * одной отрисовкой, кадр перелива только перерисовывает. [isFadeIn] — проявиться медленно; заготовки уже были на
 * экране (сосед свайпа) — сразу целиком
 */
@Composable
internal fun FileListSkeleton(
    viewType: FileViewType,
    columnCount: Int,
    isFadeIn: Boolean,
    modifier: Modifier = Modifier,
) {
    val fade = rememberSkeletonFade(isFadeIn)
    val phase = rememberSkeletonShimmerPhase()
    val paint = rememberSkeletonPaint()
    val alphas = paint.alphas
    val description = stringResource(R.string.loading)
    val tileMetrics = fileGridTileMetrics()
    Spacer(
        modifier = modifier
            .semantics { contentDescription = description }
            .graphicsLayer { alpha = fade.value }
            .drawWithCache {
                val isRtl = layoutDirection == LayoutDirection.Rtl
                val shapes = when (viewType) {
                    FileViewType.LIST -> listShapes(size)
                    FileViewType.GRID -> gridShapes(size, columnCount, tileMetrics)
                }.map { if (isRtl) it.mirrored(size.width) else it }
                val band = size.width * SKELETON_SHIMMER_BAND_FRACTION
                val outline = Stroke(width = OUTLINE_WIDTH.toPx())
                onDrawBehind {
                    val center = skeletonShimmerCenter(phase.floatValue, size.width, band, layoutDirection)
                    val brush = paint.brush(center, band)
                    for (shape in shapes) {
                        val corner = CornerRadius(shape.corner)
                        if (shape.kind == SkeletonKind.OUTLINE) {
                            drawRoundRect(paint.outlineColor, shape.rect.topLeft, shape.rect.size, corner, outline)
                            continue
                        }
                        val alpha = when (shape.kind) {
                            SkeletonKind.NAME -> alphas.name
                            SkeletonKind.DESCRIPTION -> alphas.description
                            else -> alphas.icon
                        }
                        drawRoundRect(brush, shape.rect.topLeft, shape.rect.size, corner, alpha = paint.alpha(alpha))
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
    SkeletonShape(
        kind,
        Rect(left, centerY - height / 2, left + width, centerY + height / 2),
        SKELETON_BAR_CORNER.toPx(),
    )

// Строки списка: значок, имя, подпись
private fun Density.listShapes(size: Size): List<SkeletonShape> {
    val shapes = mutableListOf<SkeletonShape>()
    val rowHeight = ROW_HEIGHT.toPx()
    val iconCenterX = ICON_CENTER_X.toPx()
    val iconCenterY = ICON_CENTER_Y.toPx()
    val iconSize = ICON_SIZE.toPx()
    val textStart = TEXT_START.toPx()
    val textWidth = (size.width - textStart - TEXT_END.toPx()).coerceAtLeast(0f)
    var top = 0f
    var index = 0
    while (top < size.height) {
        shapes += centered(SkeletonKind.ICON, iconCenterX, top + iconCenterY, iconSize, iconSize, ICON_CORNER)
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

// Полоса текста по центру: top — верх строки текста, место и высота полосы — по «массе» букв (MftlrsSkeleton.kt)
private fun Density.centeredBar(
    kind: SkeletonKind,
    centerX: Float,
    top: Float,
    width: Float,
    lineHeight: Dp,
    style: TextStyle,
): SkeletonShape =
    centered(
        kind, centerX, top + lineHeight.toPx() * SKELETON_BAR_CENTER_PER_LINE_HEIGHT, width,
        style.fontSize.toPx() * SKELETON_BAR_HEIGHT_PER_FONT_SIZE, SKELETON_BAR_CORNER,
    )

// Плитки сетки: превью с рамкой и глифом, под ним по центру имя и подпись
private fun Density.gridShapes(size: Size, columnCount: Int, metrics: FileGridTileMetrics): List<SkeletonShape> {
    val shapes = mutableListOf<SkeletonShape>()
    val tileWidth = size.width / columnCount
    val edge = metrics.edge.toPx()
    val textSpace = (tileWidth - 2 * edge).coerceAtLeast(0f)
    val thumbnailHeight = textSpace / GRID_THUMBNAIL_ASPECT_RATIO
    val captionTop = metrics.captionTop.toPx()
    val nameHeight = metrics.nameHeight.toPx()
    val tileHeight =
        edge + thumbnailHeight + captionTop + nameHeight + metrics.descriptionHeight.toPx() + metrics.bottom.toPx()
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
            val nameTop = thumbnail.bottom + captionTop
            val nameWidth = GRID_NAME_WIDTHS[index % GRID_NAME_WIDTHS.size].dp.toPx().coerceAtMost(textSpace)
            shapes += centeredBar(
                SkeletonKind.NAME, thumbnail.center.x, nameTop, nameWidth, metrics.nameHeight, metrics.nameStyle,
            )
            val descriptionWidth =
                GRID_DESCRIPTION_WIDTHS[index % GRID_DESCRIPTION_WIDTHS.size].dp.toPx().coerceAtMost(textSpace)
            shapes += centeredBar(
                SkeletonKind.DESCRIPTION, thumbnail.center.x, nameTop + nameHeight, descriptionWidth,
                metrics.descriptionHeight, metrics.descriptionStyle,
            )
            index++
        }
        top += tileHeight
    }
    return shapes
}
