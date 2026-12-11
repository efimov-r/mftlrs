/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

internal val PAGE_HEADER_HEIGHT = 48.dp
internal val PAGE_HEADER_GAP = 8.dp // от шапки до страницы; не прокручивается

// Значок 24 dp в кнопке 48 dp — на одной линии с отступом страницы
private val ICON_INSET = MFTLRS_SIDE_PADDING - 12.dp
private val TITLE_INSET = MFTLRS_SIDE_PADDING
private val TITLE_INSET_WITH_ICON = ICON_INSET + 48.dp + 4.dp

// Что в шапке у страницы. «✕» — только у первой страницы диалога с заголовком и без своей «Отмены»
@Immutable
internal class PageHeaderState(val title: String?, val hasBack: Boolean, val hasClose: Boolean) {
    val isShown: Boolean
        get() = title != null || hasBack
}

// Шапка окна: строка 48 dp — «←», заголовок, «✕» — и отступ под ней; фон как у окна: страница при смене может
// заходить под шапку. При смене страницы шапка стоит на месте: заголовок и значки меняются затуханием, заголовок
// сдвигается, если появился или ушёл «←». Всё — по доле перехода fraction, без своих анимаций. from == null — стоит
@Composable
internal fun PageHeader(
    from: PageHeaderState?,
    to: PageHeaderState,
    fraction: () -> Float,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val fromBack = from?.hasBack ?: to.hasBack
    val fromClose = from?.hasClose ?: to.hasClose
    val titleStart = { lerp(titleStart(fromBack), titleStart(to.hasBack), fraction()) }
    val titleEnd = { lerp(titleEnd(fromClose), titleEnd(to.hasClose), fraction()) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(PAGE_HEADER_HEIGHT + PAGE_HEADER_GAP)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(PAGE_HEADER_HEIGHT),
        ) {
            if (fromBack || to.hasBack) {
                HeaderIcon(
                    iconRes = androidx.appcompat.R.drawable.abc_ic_ab_back_material,
                    description = stringResource(androidx.appcompat.R.string.abc_action_bar_up_description),
                    alignment = Alignment.CenterStart,
                    alpha = { visibility(fromBack, to.hasBack, fraction()) },
                    onClick = { if (to.hasBack) onBack() }, // уходящий значок не нажимается
                )
            }
            if (from == null || from.title == to.title) { // одинаковый заголовок не мигает
                to.title?.let { HeaderTitle(it, alpha = { 1f }, start = titleStart, end = titleEnd) }
            } else {
                from.title?.let { HeaderTitle(it, alpha = { 1f - fraction() }, start = titleStart, end = titleEnd) }
                to.title?.let { HeaderTitle(it, alpha = fraction, start = titleStart, end = titleEnd) }
            }
            if (fromClose || to.hasClose) {
                HeaderIcon(
                    iconRes = R.drawable.close_icon_control_normal_24dp,
                    description = stringResource(R.string.close),
                    alignment = Alignment.CenterEnd,
                    alpha = { visibility(fromClose, to.hasClose, fraction()) },
                    onClick = { if (to.hasClose) onClose() },
                )
            }
        }
    }
}

@Composable
private fun BoxScope.HeaderIcon(
    @DrawableRes iconRes: Int,
    description: String,
    alignment: Alignment,
    alpha: () -> Float,
    onClick: () -> Unit,
) {
    // align — у обёртки: подсказка вокруг кнопки не передаёт его Box шапки
    Box(
        modifier = Modifier
            .align(alignment)
            .padding(horizontal = ICON_INSET)
            .graphicsLayer { this.alpha = alpha() },
    ) {
        MftlrsIconButton(onClick = onClick, label = description) {
            Icon(painter = painterResource(iconRes), contentDescription = null)
        }
    }
}

// Ширина — между значками; меняется вместе с их появлением
@Composable
private fun BoxScope.HeaderTitle(text: String, alpha: () -> Float, start: () -> Dp, end: () -> Dp) {
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.CenterStart)
            .layout { measurable, constraints ->
                val startPx = start().roundToPx()
                val width = (constraints.maxWidth - startPx - end().roundToPx()).coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) { placeable.place(startPx, 0) }
            }
            .graphicsLayer { this.alpha = alpha() },
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        style = MaterialTheme.typography.titleLarge,
    )
}

private fun titleStart(hasBack: Boolean) = if (hasBack) TITLE_INSET_WITH_ICON else TITLE_INSET

private fun titleEnd(hasClose: Boolean) = if (hasClose) TITLE_INSET_WITH_ICON else TITLE_INSET

private fun visibility(from: Boolean, to: Boolean, fraction: Float): Float {
    val start = if (from) 1f else 0f
    val end = if (to) 1f else 0f
    return start + (end - start) * fraction
}
