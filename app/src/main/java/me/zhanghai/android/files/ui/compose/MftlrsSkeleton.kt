/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R

// Заготовки — индикатор того, чья форма известна заранее (decisions.md, «Индикаторы загрузки…», вид 1): строки
// главного экрана (FileListSkeleton), значения строк — MftlrsSkeletonText. Вид у всех один: плотность — цвет текста темы
// с прозрачностью, перелив — один блик слева направо, проявление — медленное в начале, без задержки; пришли данные —
// сразу на место заготовки, без перекрёстного проявления

// Проявление медленное в начале (квадрат времени: к 100 мс — 11 %, к 200 — 44 %): быстрые данные сменят заготовку
// раньше, чем её станет видно (владелец, 2026-12-17)
private const val FADE_IN_MILLIS = 300

// Перелив: блик проходит от начала к концу за период; полуширина блика — доля ширины. Фаза — по часам кадров: у всех
// заготовок экрана одна волна
private const val SHIMMER_PERIOD_NANOS = 1_500_000_000L
internal const val SKELETON_SHIMMER_BAND_FRACTION = 0.35f

// Высота полосы — доля кегля: у имени строки (16 sp) 10 dp, у подписи (14 sp) 8,5 dp — по «массе» букв (FileListSkeleton)
internal const val SKELETON_BAR_HEIGHT_PER_FONT_SIZE = 0.625f

// Центр полосы ниже середины строки текста: середина «массы» строчных — над базовой линией на половину высоты строчных,
// а строка с запасом сверху (bodyLarge: 24 sp на 16 sp, центр букв — на 13,5 из 24)
internal const val SKELETON_BAR_CENTER_PER_LINE_HEIGHT = 0.5625f
internal val SKELETON_BAR_CORNER = 3.dp

// Плотность заготовок — цвет текста темы с прозрачностью, близко к «массе» того, что встанет на их место: пиксели букв
// и значков, размазанные по полосе, темнят фон примерно так же (замер по снимкам Infinix, 2026-12-17: имя — 0,28 в
// светлой и 0,32 в тёмной, подпись — 0,22 и 0,24, значок — 0,19–0,26 и 0,24–0,42), чуть легче — заготовка не тяжелее
// строки. В тёмной теме текст на фоне весит больше. Блик светлее заготовок в обеих темах
internal class SkeletonAlphas(val name: Float, val description: Float, val icon: Float, val highlight: Float)

private val LIGHT_ALPHAS = SkeletonAlphas(name = 0.24f, description = 0.19f, icon = 0.2f, highlight = 0.5f)
private val DARK_ALPHAS = SkeletonAlphas(name = 0.27f, description = 0.2f, icon = 0.24f, highlight = 1.5f)

// Краска заготовок по теме. Цвета блика — относительно самой плотной точки (peak): прозрачность заготовки умножает их
// при отрисовке — alpha(…)
internal class SkeletonPaint(
    val alphas: SkeletonAlphas,
    private val baseColor: Color,
    private val highlightColor: Color,
    private val peak: Float,
    val outlineColor: Color,
) {
    // Блик с центром в center (по горизонтали) и полушириной band
    fun brush(center: Float, band: Float): Brush =
        Brush.horizontalGradient(
            colors = listOf(baseColor, highlightColor, baseColor),
            startX = center - band,
            endX = center + band,
        )

    fun alpha(alpha: Float): Float = alpha * peak
}

@Composable
internal fun rememberSkeletonPaint(): SkeletonPaint {
    val colors = MaterialTheme.colorScheme
    val alphas = if (colors.surface.luminance() < 0.5f) DARK_ALPHAS else LIGHT_ALPHAS
    return remember(colors, alphas) {
        val peak = maxOf(1f, alphas.highlight)
        SkeletonPaint(
            alphas = alphas,
            baseColor = colors.onSurface.copy(alpha = 1f / peak),
            highlightColor = colors.onSurface.copy(alpha = alphas.highlight / peak),
            peak = peak,
            outlineColor = colors.outlineVariant,
        )
    }
}

// Фаза перелива 0..1
@Composable
internal fun rememberSkeletonShimmerPhase(): FloatState {
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { phase.floatValue = (it % SHIMMER_PERIOD_NANOS).toFloat() / SHIMMER_PERIOD_NANOS }
        }
    }
    return phase
}

// Центр блика при ширине width: от -band до width + band за период; справа налево — зеркально
internal fun skeletonShimmerCenter(phase: Float, width: Float, band: Float, layoutDirection: LayoutDirection): Float {
    val travel = -band + (width + 2 * band) * phase
    return if (layoutDirection == LayoutDirection.Rtl) width - travel else travel
}

// Прозрачность проявления: isFadeIn — медленно с нуля ([FADE_IN_MILLIS]), иначе сразу целиком (заготовки уже были на
// экране — сосед свайпа)
@Composable
internal fun rememberSkeletonFade(isFadeIn: Boolean): Animatable<Float, AnimationVector1D> {
    val fade = remember { Animatable(if (isFadeIn) 0f else 1f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(FADE_IN_MILLIS, easing = { it * it })) }
    return fade
}

/**
 * Заготовка значения в строке текста, пока оно грузится: полоса ширины [width] от начала строки, высотой и на месте
 * букв стиля [style]; высота — строка этого стиля, как у одной строки текста: пришло значение — строка не меняет высоты.
 * Блик идёт по всей ширине места — у заготовок одной ширины (строки окна) одна волна. [isSecondary] — на месте подписи
 * (цвет `onSurfaceVariant`): полоса бледнее, как подпись в заготовках списка. Для TalkBack — [description]: по умолчанию
 * «Загрузка», null — заготовку не читать (вторая строка того же значения)
 */
@Composable
fun MftlrsSkeletonText(
    width: Dp,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    isSecondary: Boolean = false,
    description: String? = stringResource(R.string.loading),
) {
    val fade = rememberSkeletonFade(isFadeIn = true)
    val phase = rememberSkeletonShimmerPhase()
    val paint = rememberSkeletonPaint()
    val density = LocalDensity.current
    val lineHeight = with(density) { style.lineHeight.toDp() }
    val barHeight = with(density) { (style.fontSize * SKELETON_BAR_HEIGHT_PER_FONT_SIZE).toDp() }
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(lineHeight)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .graphicsLayer { alpha = fade.value }
            .drawWithCache {
                val band = size.width * SKELETON_SHIMMER_BAND_FRACTION
                val barSize = Size(width.toPx().coerceAtMost(size.width), barHeight.toPx())
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - barSize.width else 0f
                val topLeft = Offset(left, size.height * SKELETON_BAR_CENTER_PER_LINE_HEIGHT - barSize.height / 2)
                val corner = CornerRadius(SKELETON_BAR_CORNER.toPx())
                val alpha = paint.alpha(if (isSecondary) paint.alphas.description else paint.alphas.name)
                onDrawBehind {
                    val center = skeletonShimmerCenter(phase.floatValue, size.width, band, layoutDirection)
                    drawRoundRect(paint.brush(center, band), topLeft, barSize, corner, alpha = alpha)
                }
            },
    )
}
