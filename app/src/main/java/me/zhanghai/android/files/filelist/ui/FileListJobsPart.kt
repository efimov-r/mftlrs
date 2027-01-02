/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobPause
import me.zhanghai.android.files.filejob.FileJobProgress
import me.zhanghai.android.files.filejob.FileJobResult
import me.zhanghai.android.files.filejob.TransferText
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MovedPressGuard
import me.zhanghai.android.files.ui.compose.guardPressesAfterMove
import kotlin.math.floor

// Операции с файлами на островке (FileListIsland): строка на операцию — заголовок, полоса, ✕ напротив полосы, цифры.
// Две видны целиком; с трёх — заголовок «Операции: N» со стрелкой сразу после текста, свёрнуто — две последние,
// развёрнуто — все (выше maxRowsHeight — прокрутка). Скрытую операцию запустили снова — её строка видна, пока на ней
// «Уже идёт». Плашка прижата к низу и растёт вверх: у свёрнутого стрелка вверх,
// у развёрнутого — вниз. Под ней выделение (isCompact) — только последняя и «Ещё операций: N», без разворота. Строки
// появляются и уходят по высоте; ушедшая операция держит место, пока не уедет. Ширина — вся, что даёт плашка: цифры
// меняются каждую секунду, по тексту плашка дёргалась бы

// internal — общие с отметкой «Список не обновлён» (FileListRefreshFailurePart): её текст и ↻ — на тех же линиях
internal val ROW_START_PADDING = 20.dp
internal val ROW_END_PADDING = 4.dp // ✕ — кнопка 48 dp: значок на 16 dp от края, как стрелка заголовка
internal val ROW_VERTICAL_PADDING = 8.dp
private val ROW_LINE_GAP = 6.dp // между заголовком, полосой и цифрами
internal val TRAILING_SIZE = 48.dp
private val HEADER_HEIGHT = 40.dp
private val HEADER_ARROW_SIZE = 20.dp
private val HEADER_ARROW_GAP = 4.dp
internal val PART_VERTICAL_PADDING = 4.dp
private const val COLLAPSED_ROW_COUNT = 2 // как без заголовка: две строки видны всегда
private val SCROLLBAR_WIDTH = 3.dp
private val SCROLLBAR_END = 4.dp // от края плашки; ✕ начинается на 16 dp
private val SCROLLBAR_INSET = 6.dp // сверху и снизу дорожки
private val SCROLLBAR_MIN_THUMB = 16.dp
private const val SCROLLBAR_TRACK_ALPHA = 0.15f
private const val SCROLLBAR_THUMB_ALPHA = 0.6f

private const val FRACTION_MILLIS = 1000 // доля приходит раз в 0,5–1 с: полоса едет к ней равномерно, без остановок
private const val REPEAT_TEXT_MILLIS = 1500L // «Уже идёт» вместо цифр
private const val FLASH_ALPHA = 0.16f

@Composable
internal fun FileListJobsPart(
    jobs: List<FileJobProgress>,
    isCompact: Boolean,
    maxRowsHeight: Dp,
    onFailureShown: (Int) -> Unit, // строка ошибки нарисована; вызывается при отрисовке, повторно — тоже
    onClose: (Int) -> Unit,
    onCopySend: (Int) -> Unit,
) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val rows = remember { JobRows() }
    val entries = rows.update(jobs)
    val shownIds = shownJobIds(
        ids = jobs.map { it.id },
        count = when {
            isCompact -> 1
            jobs.size >= 3 && !isExpanded -> COLLAPSED_ROW_COUNT
            else -> jobs.size
        },
        repeatedId = repeatedJobId(jobs),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = PART_VERTICAL_PADDING),
    ) {
        val header = when {
            isCompact && jobs.size >= 2 -> JobsHeader(
                stringResource(R.string.file_job_island_more_format, jobs.size - 1),
                isExpandable = false,
            )
            !isCompact && jobs.size >= 3 -> JobsHeader(
                stringResource(R.string.file_job_island_count_format, jobs.size),
                isExpandable = true,
            )
            else -> null
        }
        // Пока заголовок уходит, текст у него прежний
        val lastHeader = remember { arrayOf(header) }
        if (header != null) lastHeader[0] = header
        AnimatedVisibility(
            visible = header != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            lastHeader[0]?.let { JobsHeaderRow(it, isExpanded) { expanded -> isExpanded = expanded } }
        }
        // Развёрнутый список — целыми строками, сколько их влезает в maxRowsHeight (не меньше двух), прокрутка доводит до
        // целой строки: в покое половинок нет. Прижат к низу, как вся плашка: последние операции (их видно и в свёрнутом
        // виде) на месте, ранние — выше. Пока что-то скрыто, справа тонкая полоса прокрутки
        val scrollState = rememberScrollState()
        val rowHeight = remember { mutableIntStateOf(0) } // px; строки одной высоты
        val rowsMaxHeight = with(LocalDensity.current) {
            val height = rowHeight.intValue
            if (height == 0) {
                maxRowsHeight
            } else {
                (height * maxOf(COLLAPSED_ROW_COUNT, (maxRowsHeight.toPx() / height).toInt())).toDp()
            }
        }
        val flingBehavior = rememberSnapFlingBehavior(remember(scrollState) { RowSnap(scrollState, rowHeight) })
        val scrollbarColor = MaterialTheme.colorScheme.onSurfaceVariant
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = rowsMaxHeight)
                .drawWithContent {
                    drawContent()
                    drawRowsScrollbar(scrollState, scrollbarColor)
                },
        ) {
            Column(
                modifier = Modifier.verticalScroll(
                    state = scrollState,
                    flingBehavior = flingBehavior,
                    reverseScrolling = true,
                ),
            ) {
                entries.forEach { entry ->
                    key(entry.id) {
                        entry.visibility.targetState = entry.isPresent && entry.id in shownIds
                        AnimatedVisibility(
                            visibleState = entry.visibility,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            JobRow(
                                job = entry.job,
                                modifier = Modifier.onSizeChanged {
                                    if (it.height > rowHeight.intValue) rowHeight.intValue = it.height
                                },
                                onFailureShown = { onFailureShown(entry.id) },
                                onClose = { onClose(entry.id) },
                                onCopySend = { onCopySend(entry.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

// Операция, которую только что запустили снова, — пока её строка отвечает «Уже идёт»
@Composable
private fun repeatedJobId(jobs: List<FileJobProgress>): Int? {
    val lastRepeated = jobs.maxByOrNull { it.repeatMillis }?.takeIf { it.repeatMillis > 0L }
    var repeatedId by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(lastRepeated?.id, lastRepeated?.repeatMillis) {
        val leftMillis = repeatTextLeftMillis(lastRepeated?.repeatMillis ?: 0L)
        repeatedId = lastRepeated?.id?.takeIf { leftMillis > 0L }
        delay(leftMillis)
        repeatedId = null
    }
    return repeatedId
}

private fun repeatTextLeftMillis(repeatMillis: Long): Long =
    if (repeatMillis == 0L) 0L else repeatMillis + REPEAT_TEXT_MILLIS - SystemClock.uptimeMillis()

// Строки, которые видны: count последних; repeatedId скрыта среди остальных — на месте первой из них
internal fun shownJobIds(ids: List<Int>, count: Int, repeatedId: Int?): Set<Int> {
    val lastIds = ids.takeLast(count)
    if (repeatedId == null || repeatedId in lastIds || repeatedId !in ids) return lastIds.toSet()
    return lastIds.drop(1).toSet() + repeatedId
}

// Доводка прокрутки до целой строки: список целыми строками и строки одной высоты — границы строк кратны высоте
private class RowSnap(private val state: ScrollState, private val rowHeight: IntState) : SnapLayoutInfoProvider {
    override fun calculateSnapOffset(velocity: Float): Float {
        val height = rowHeight.intValue.toFloat()
        if (height <= 0f) return 0f
        val position = state.value.toFloat()
        val lower = floor(position / height) * height
        val upper = minOf(lower + height, state.maxValue.toFloat())
        val target = when {
            velocity > 0f -> upper
            velocity < 0f -> lower
            position - lower < upper - position -> lower
            else -> upper
        }
        return target - position
    }
}

// Тонкая полоса прокрутки у правого края: дорожка и ручка, пока что-то скрыто. Прокрутка от низа: 0 — ручка внизу
private fun DrawScope.drawRowsScrollbar(state: ScrollState, color: Color) {
    val maxValue = state.maxValue
    if (maxValue <= 0) return
    val inset = SCROLLBAR_INSET.toPx()
    val width = SCROLLBAR_WIDTH.toPx()
    val trackHeight = size.height - inset * 2
    val thumbHeight = (trackHeight * size.height / (size.height + maxValue))
        .coerceAtLeast(SCROLLBAR_MIN_THUMB.toPx())
    val thumbTop = inset + (trackHeight - thumbHeight) * (1f - state.value.toFloat() / maxValue)
    val x = size.width - SCROLLBAR_END.toPx() - width
    val radius = CornerRadius(width / 2)
    drawRoundRect(
        color = color.copy(alpha = SCROLLBAR_TRACK_ALPHA),
        topLeft = Offset(x, inset),
        size = Size(width, trackHeight),
        cornerRadius = radius,
    )
    drawRoundRect(
        color = color.copy(alpha = SCROLLBAR_THUMB_ALPHA),
        topLeft = Offset(x, thumbTop),
        size = Size(width, thumbHeight),
        cornerRadius = radius,
    )
}

private class JobsHeader(val text: String, val isExpandable: Boolean)

// Над строками: «Операции: N» со стрелкой сразу после текста (нажимается вся строка; справа — только ✕ строк, рядом с
// ними стрелку легко спутать) или «Ещё операций: N» без неё. Стрелка — куда появятся строки: свёрнуто — вверх
@Composable
private fun JobsHeaderRow(header: JobsHeader, isExpanded: Boolean, onExpandedChange: (Boolean) -> Unit) {
    val arrowRotation by animateFloatAsState(if (isExpanded) 0f else 180f, label = "arrow")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT)
            .then(
                if (header.isExpandable) {
                    Modifier.toggleable(value = isExpanded, role = Role.Button, onValueChange = onExpandedChange)
                } else {
                    Modifier
                }
            )
            .padding(start = ROW_START_PADDING, end = ROW_START_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = header.text,
            modifier = Modifier.weight(1f, fill = false),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
        )
        if (header.isExpandable) {
            Icon(
                painter = painterResource(R.drawable.expand_more_icon_control_normal_24dp),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = HEADER_ARROW_GAP)
                    .size(HEADER_ARROW_SIZE)
                    .rotate(arrowRotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun JobRow(
    job: FileJobProgress,
    modifier: Modifier = Modifier,
    onFailureShown: () -> Unit,
    onClose: () -> Unit,
    onCopySend: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val result = job.result
    val isFailed = result is FileJobResult.Failed || result is FileJobResult.Unsent
    // Ту же операцию запустили снова: строка дважды вспыхивает, вместо цифр — «Уже идёт»
    val flash = remember { Animatable(0f) }
    var isRepeatTextShown by remember { mutableStateOf(false) }
    LaunchedEffect(job.repeatMillis) {
        val leftMillis = repeatTextLeftMillis(job.repeatMillis)
        if (leftMillis <= 0L) return@LaunchedEffect
        isRepeatTextShown = true
        launch {
            repeat(2) {
                flash.animateTo(1f, tween(150))
                flash.animateTo(0f, tween(350))
            }
        }
        delay(leftMillis)
        isRepeatTextShown = false
    }
    val pause = job.pause
    val text = when {
        isRepeatTextShown && result == null -> AnnotatedString(stringResource(R.string.file_job_island_repeated))
        result is FileJobResult.Done -> AnnotatedString(
            TransferText.join(
                listOfNotNull(
                    stringResource(R.string.file_job_island_done),
                    result.skippedCount.takeIf { it > 0 }?.let {
                        stringResource(R.string.file_job_island_skipped_format, it)
                    },
                )
            )
        )
        pause != null -> pauseText(stringResource(pause.textRes), job.figures, colorScheme.primary)
        else -> AnnotatedString(job.text.orEmpty()) // пустая строка держит высоту: подготовка без цифр
    }
    val flashColor = colorScheme.primary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                if (result is FileJobResult.Failed) onFailureShown()
                if (flash.value > 0f) drawRect(flashColor.copy(alpha = FLASH_ALPHA * flash.value))
            }
            .padding(start = ROW_START_PADDING, end = ROW_END_PADDING)
            .padding(vertical = ROW_VERTICAL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            // TalkBack: строка — одним текстом; вслух сама — только конец и ошибка, ход — нет (меняется раз в 0,5–1 с)
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {
                    if (result != null) liveRegion = LiveRegionMode.Polite
                },
        ) {
            // У ошибки красное — только причина (главное в строке) и заполненная часть полосы: заголовок и дорожка
            // как у идущей, иначе красного слишком много, а причина тише заголовка
            Text(
                text = job.title,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(ROW_LINE_GAP))
            // На паузе бегущая полоса (подготовка) не бежит — пустая, как у ошибки
            JobProgressBar(if (pause == FileJobPause.PAUSED) job.fraction ?: 0f else job.fraction, isFailed)
            Spacer(modifier = Modifier.height(ROW_LINE_GAP))
            Text(
                text = text,
                color = if (isFailed) colorScheme.error else colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (result is FileJobResult.Done && result.skippedCount == 0) {
            // Готово — уйдёт само: вместо ✕ галочка
            Box(modifier = Modifier.size(TRAILING_SIZE), contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.check_icon_control_normal_24dp),
                    contentDescription = null,
                    tint = colorScheme.primary,
                )
            }
        } else {
            // ✕ ещё 0,3 с не нажимается, если встал под палец сам: ушла соседняя строка (двойной тап остановил бы и эту
            // операцию) или операция кончилась и «Отмена» стала «Закрыть» — ошибку убрали бы, не увидев
            key(result == null) {
                val pressGuard = remember { MovedPressGuard() }
                Row(modifier = Modifier.guardPressesAfterMove(pressGuard)) {
                    if (result is FileJobResult.Unsent) {
                        TrailingButton(
                            R.drawable.refresh_icon_control_normal_24dp,
                            stringResource(if (result.isOnServer) R.string.unsent_copy_send else R.string.retry),
                            onCopySend,
                        )
                        TrailingButton(
                            R.drawable.delete_icon_control_normal_24dp, stringResource(R.string.unsent_copy_delete),
                            onClose,
                        )
                    } else {
                        TrailingButton(
                            R.drawable.close_icon_control_normal_24dp,
                            stringResource(if (result == null) android.R.string.cancel else R.string.close), onClose,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailingButton(@DrawableRes iconRes: Int, label: String, onClick: () -> Unit) {
    MftlrsIconButton(
        onClick = onClick,
        label = label,
        modifier = Modifier.size(TRAILING_SIZE),
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) {
        Icon(painter = painterResource(iconRes), contentDescription = null)
    }
}

// «Приостановлено · 12 из 40»: слово — цветом, по нему видно, что операция стоит (полоса та же). Слово впереди: в конце
// длинной строки его обрезало бы
private fun pauseText(word: String, figures: String, wordColor: Color): AnnotatedString {
    val text = TransferText.join(listOfNotNull(word, figures.takeIf { it.isNotEmpty() }))
    return AnnotatedString(text, listOf(AnnotatedString.Range(SpanStyle(color = wordColor), 0, word.length)))
}

// Доля известна — полоса едет к ней плавно; нет (подготовка) — бегущая. У ошибки заполненная часть — цвета ошибки,
// стоит, где упала; дорожка — как всегда. Для TalkBack полосы нет: доля — в цифрах под ней
@Composable
private fun JobProgressBar(fraction: Float?, isFailed: Boolean) {
    val colorScheme = MaterialTheme.colorScheme
    val color = if (isFailed) colorScheme.error else colorScheme.primary
    val trackColor = ProgressIndicatorDefaults.linearTrackColor
    val modifier = Modifier
        .fillMaxWidth()
        .clearAndSetSemantics {}

    if (fraction == null) {
        LinearProgressIndicator(modifier = modifier, color = color, trackColor = trackColor)
        return
    }
    val shownFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(FRACTION_MILLIS, easing = LinearEasing),
        label = "fraction",
    )
    LinearProgressIndicator(
        progress = { shownFraction },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        drawStopIndicator = {}, // точка в конце дорожки M3: полоса длинная и кончается у ✕, конец и так виден
    )
}

// Строки на экране: новые — в конец и появляются (кроме тех, что были с самого начала: плашка появляется сама);
// ушедшие остаются на своём месте, пока не уедут
private class JobRows {
    private val entries = mutableListOf<JobRowEntry>()
    private var isFirstUpdate = true

    fun update(jobs: List<FileJobProgress>): List<JobRowEntry> {
        entries.removeAll { !it.isPresent && it.visibility.isIdle && !it.visibility.currentState }
        val ids = jobs.mapTo(HashSet()) { it.id }
        entries.forEach { it.isPresent = it.id in ids }
        for (job in jobs) {
            val entry = entries.find { it.id == job.id }
            if (entry != null) {
                entry.job = job
            } else {
                entries += JobRowEntry(job, isFirstUpdate)
            }
        }
        isFirstUpdate = false
        return entries.toList()
    }
}

private class JobRowEntry(var job: FileJobProgress, isVisible: Boolean) {
    val id = job.id
    var isPresent = true
    val visibility = MutableTransitionState(isVisible)
}
