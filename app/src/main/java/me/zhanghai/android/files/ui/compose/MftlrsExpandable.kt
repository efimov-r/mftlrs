/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_VERTICAL_PADDING
import me.zhanghai.android.files.ui.theme.MFTLRS_SECTION_DIVIDER_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// Сворачиваемое: заголовок раздела, сворачиваемая строка списка и раскрываемое содержимое под ними. Стрелка вниз
// справа поворачивается вверх у раскрытого, вся строка заголовка нажимается

// Заголовок раздела: разделитель, название цвета primary, стрелка. Строки раздела — MftlrsExpandableContent под ним
// или свои элементы ленивого списка. horizontalPadding — 0, если отступы по бокам уже у родителя (MftlrsChoice)
@Composable
fun MftlrsSectionHeader(
    title: String,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    horizontalPadding: Dp = MFTLRS_SIDE_PADDING,
) {
    Column {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = MFTLRS_SECTION_DIVIDER_GAP),
        )
        ExpandableTitleRow(
            title = title,
            isExpanded = isExpanded,
            onExpandedChange = onExpandedChange,
            textStyle = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.primary),
            modifier = Modifier.padding(horizontal = horizontalPadding),
        )
    }
}

// Сворачиваемая строка списка: название bodyLarge и стрелка, без разделителя; раскрытое — content под ней. Спокойнее
// раздела: таких строк в списке десятки (разрешения APK). supportingText — под названием, bodyMedium onSurfaceVariant:
// что внутри свёрнутого («Дополнительно» формы FTP — «Пассивный · UTF-8»). Раскрытое — вложенным (владелец, 2026-12-06,
// проба варианта 3: иначе раскрытое не связано со строкой и сливается со следующей): сдвинуто на EXPANDED_INDENT, слева —
// тонкая черта на уровне начала текста строки, от её низа до конца раскрытого; внизу — EXPANDED_BOTTOM_PADDING.
// isNested = false — без черты и отступа: раскрытое с элементами во всю ширину (сегменты «Активный | Пассивный» в
// «Дополнительно» FTP) рядом с чертой выглядит плохо (владелец, 2026-12-06)
@Composable
fun MftlrsExpandableRow(
    title: String,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    supportingText: String? = null,
    isNested: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ExpandableTitleRow(
        title = title,
        isExpanded = isExpanded,
        onExpandedChange = onExpandedChange,
        textStyle = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = MFTLRS_ROW_VERTICAL_PADDING),
        supportingText = supportingText,
    )
    if (!isNested) {
        MftlrsExpandableContent(isExpanded, content)
        return
    }
    MftlrsExpandableContent(isExpanded) {
        val lineColor = MaterialTheme.colorScheme.outlineVariant
        Column(
            modifier = Modifier
                .drawBehind {
                    val x = (MFTLRS_SIDE_PADDING + EXPANDED_LINE_WIDTH / 2).toPx()
                    drawLine(
                        color = lineColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = EXPANDED_LINE_WIDTH.toPx(),
                    )
                }
                .padding(start = EXPANDED_INDENT),
            content = content,
        )
        Spacer(modifier = Modifier.height(EXPANDED_BOTTOM_PADDING))
    }
}

// Раскрытое: черта под началом текста строки, текст раскрытого — на EXPANDED_INDENT правее
private val EXPANDED_INDENT = 16.dp
private val EXPANDED_LINE_WIDTH = 2.dp
private val EXPANDED_BOTTOM_PADDING = 8.dp

// Содержимое под заголовком: раскрывается по вертикали с затуханием; в композиции — только раскрытое
@Composable
fun MftlrsExpandableContent(isExpanded: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = isExpanded,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

// modifier — отступы внутри нажимаемой строки
@Composable
private fun ExpandableTitleRow(
    title: String,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    textStyle: TextStyle,
    modifier: Modifier,
    supportingText: String? = null,
) {
    val arrowRotation by animateFloatAsState(if (isExpanded) 180f else 0f, label = "arrow")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .toggleable(value = isExpanded, role = Role.Button, onValueChange = onExpandedChange)
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = textStyle)
            supportingText?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.expand_more_icon_control_normal_24dp),
            contentDescription = null,
            modifier = Modifier
                .padding(start = MFTLRS_ICON_TEXT_GAP)
                .rotate(arrowRotation),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
