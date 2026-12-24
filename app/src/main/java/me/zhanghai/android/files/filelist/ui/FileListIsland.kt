/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobProgresses
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.fileJobFailureNotices
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_FLOATING
import kotlin.math.roundToInt

// Островок внизу главного экрана: одна плашка, сверху — операции с файлами (FileListJobsPart, todo, пункт 17, шаг 9.2),
// снизу — выделение (FileListSelectionPart). Плашка появляется снизу, когда появилась первая часть, и уезжает с
// последней. Части внутри появляются и уходят по высоте, низ плашки на месте: кнопки выделения не двигаются. Ширина —
// по самой широкой части (операции — вся, что есть, до ISLAND_MAX_WIDTH), меняется плавно; выделение — по центру.
// Пустое место слоя не забирает касания: список под ним работает

private val ISLAND_MAX_WIDTH = 640.dp
private val SHADOW_SPACE = 12.dp // запас буфера прозрачности под тень MFTLRS_ELEVATION_FLOATING; меньше screen_edge_margin
private val DIVIDER_INSET = 20.dp // как начало текста строк операций
private val DIVIDER_THICKNESS = 1.dp
private val DIVIDER_RAISE = 2.dp // над границей частей: снизу у операций 12 dp, сверху у выделения 8 dp

private val WIDTH_SPEC = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f) // как у expandVertically

@Composable
internal fun FileListIsland(
    selection: FileListUiState.SelectionBar,
    bottomPadding: Dp, // над нижней панелью или панелью навигации
    startPadding: Dp, // панели навигации сбоку (ландшафт)
    endPadding: Dp,
    onSelectionAction: (FileListSelectionAction) -> Unit,
    onSpaceChange: (Dp) -> Unit, // высота плашки, пока она на экране, иначе 0: над ней FAB и конец списка
) {
    val jobs by FileJobProgresses.shown.collectAsStateWithLifecycle()
    val margin = dimensionResource(R.dimen.screen_edge_margin)
    val density = LocalDensity.current
    val isShown = jobs.isNotEmpty() || selection.isVisible
    // Части уезжают с прежним видом: при снятии последней отметки и конце операций он уже другой. Пока плашка
    // уезжает целиком, части в ней не меняются
    val lastSelection = remember { arrayOf(selection) }
    if (selection.isVisible) lastSelection[0] = selection
    val lastJobs = remember { arrayOf(jobs) }
    if (jobs.isNotEmpty()) lastJobs[0] = jobs
    val lastParts = remember { booleanArrayOf(false, false) }
    if (isShown) {
        lastParts[0] = jobs.isNotEmpty()
        lastParts[1] = selection.isVisible
    }
    val isJobsPartShown = lastParts[0]
    val isSelectionPartShown = lastParts[1]

    val plateHeight = remember { intArrayOf(0) }
    val currentIsShown by rememberUpdatedState(isShown)
    val currentOnSpaceChange by rememberUpdatedState(onSpaceChange)
    LaunchedEffect(isShown) {
        currentOnSpaceChange(if (isShown) with(density) { plateHeight[0].toDp() } else 0.dp)
    }

    // Отступы — за вычетом запаса под тень (ниже)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = margin + startPadding - SHADOW_SPACE,
                end = margin + endPadding - SHADOW_SPACE,
                bottom = margin + bottomPadding - SHADOW_SPACE,
            ),
    ) {
        val maxPlateWidth = minOf(maxWidth - SHADOW_SPACE * 2, ISLAND_MAX_WIDTH)
        val maxJobRowsHeight = maxHeight / 3
        // fadeIn/fadeOut рисуют содержимое в буфер его размера: был бы по плашке — тень обрезана до конца анимации и в
        // последнем кадре возникает рывком (gotchas.md). Плашка — с запасом SHADOW_SPACE вокруг: тень целиком и гаснет
        // вместе с ней. Без буфера (ModulateAlpha, как у FAB) тень не гаснет, а внутренний фон плашки просвечивает
        // отдельным прямоугольником
        AnimatedVisibility(
            visible = isShown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Box(modifier = Modifier.padding(SHADOW_SPACE)) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = maxPlateWidth)
                        .onSizeChanged {
                            plateHeight[0] = it.height
                            if (currentIsShown) currentOnSpaceChange(with(density) { it.height.toDp() })
                        },
                    shape = MaterialTheme.shapes.large, // как у FAB над ней и у меню
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = MFTLRS_ELEVATION_FLOATING,
                ) {
                    // Черта между операциями и выделением — посередине промежутка между ними, плашка от неё не выше;
                    // отступы — по началу текста строк. Есть, пока видны обе части
                    val jobsPartHeight = remember { mutableIntStateOf(0) }
                    val dividerAlpha by animateFloatAsState(
                        targetValue = if (isJobsPartShown && isSelectionPartShown) 1f else 0f,
                        label = "dividerAlpha",
                    )
                    val dividerColor = MaterialTheme.colorScheme.outlineVariant
                    Column(
                        modifier = Modifier
                            .drawBehind {
                                if (dividerAlpha == 0f) return@drawBehind
                                val y = jobsPartHeight.intValue - DIVIDER_RAISE.toPx()
                                drawLine(
                                    color = dividerColor.copy(alpha = dividerColor.alpha * dividerAlpha),
                                    start = Offset(DIVIDER_INSET.toPx(), y),
                                    end = Offset(size.width - DIVIDER_INSET.toPx(), y),
                                    strokeWidth = DIVIDER_THICKNESS.toPx(),
                                )
                            }
                            .animateWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedVisibility(
                            visible = isJobsPartShown,
                            modifier = Modifier.onSizeChanged { jobsPartHeight.intValue = it.height },
                            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                        ) {
                            FileListJobsPart(
                                jobs = jobs.ifEmpty { lastJobs[0] },
                                isCompact = isSelectionPartShown,
                                maxRowsHeight = maxJobRowsHeight,
                                onFailureShown = { fileJobFailureNotices.onShown(it) },
                                onClose = { FileJobService.cancelJob(it) },
                            )
                        }
                        AnimatedVisibility(
                            visible = isSelectionPartShown,
                            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                        ) {
                            FileListSelectionPart(
                                state = lastSelection[0],
                                maxWidth = maxPlateWidth,
                                onAction = onSelectionAction,
                            )
                        }
                    }
                }
            }
        }
    }
}

// Ширина по содержимому, но меняется плавно: содержимое — по центру, что шире — обрезано по бокам. Высота — сразу.
// Ширина отличается от содержимого на чётное число пикселей: иначе плашку на экране и содержимое в плашке центровки
// округляли бы по-своему и содержимое каждый кадр прыгало бы на пиксель влево-вправо
@Composable
private fun Modifier.animateWidth(): Modifier {
    val scope = rememberCoroutineScope()
    val holder = remember { WidthAnimation() }

    return this
        .clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minWidth = 0))
            val target = placeable.width.toFloat()
            val animatable = holder.animatable ?: Animatable(target).also { holder.animatable = it }
            if (holder.target != target) {
                holder.target = target
                scope.launch { animatable.animateTo(target, WIDTH_SPEC) }
            }
            var width = animatable.value.roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
            if ((width - placeable.width) % 2 != 0) {
                width += if (width + 1 <= constraints.maxWidth) 1 else -1
            }
            layout(width, placeable.height) {
                placeable.place((width - placeable.width) / 2, 0)
            }
        }
}

private class WidthAnimation {
    var animatable: Animatable<Float, AnimationVector1D>? = null
    var target = Float.NaN
}
