/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.ui.compose.MftlrsCopyButton
import me.zhanghai.android.files.ui.compose.MftlrsExpandableContent
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsNavigationArrow
import me.zhanghai.android.files.ui.compose.MftlrsSectionHeader
import me.zhanghai.android.files.ui.compose.MftlrsSkeletonText
import me.zhanghai.android.files.ui.compose.MftlrsStatefulContent
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_VERTICAL_PADDING
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.showToast

// Кнопка-значок 48 dp у правого края: значок — на линии отступа окна
private val ICON_BUTTON_INSET = 12.dp

// Заготовка значения — как короткое значение («19 дек. 2026 г., 14:05»)
private val DEFAULT_SKELETON_WIDTH = 152.dp

// Раздел «Свойств» под общими полями: заголовок MftlrsSectionHeader, под ним содержимое — есть в композиции, только
// пока раздел раскрыт (данные грузятся при первом раскрытии)
@Composable
internal fun FilePropertiesSection(
    title: String,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    MftlrsSectionHeader(title, isExpanded, onExpandedChange)
    MftlrsExpandableContent(isExpanded, content)
}

// Содержимое раздела по Stateful (читать — rememberMftlrsLoad): пока данных нет — загрузка или ошибка в блоке под
// заголовком; с данными — строки content, ошибка повторной загрузки — тостом. Отступов по бокам нет: строки
// FilePropertyItem подсвечиваются во всю ширину, остальное (кнопки, поле) ставит MFTLRS_SIDE_PADDING само
@Composable
internal fun <T> FilePropertiesStatefulItems(
    stateful: Stateful<T>?,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val value = stateful?.value
    val context = LocalContext.current

    LaunchedEffect(stateful) {
        if (stateful is Failure && value != null) context.showToast(stateful.throwable.toString())
    }

    MftlrsStatefulContent(stateful) { value ->
        Column(modifier = Modifier.fillMaxWidth()) {
            content(value)
        }
    }
}

// Версия содержимого файла: сменилась — данные разделов и суммы устарели
internal val FileItem.contentVersion: Any
    get() = attributes.size() to attributes.lastModifiedTime()

// Кнопка-значок строки рядом с копированием: «На карте», «Перейти». Значок — узнаваемый, подпись — для TalkBack
internal class FilePropertyAction(
    @DrawableRes val iconRes: Int,
    val contentDescription: String,
    val onClick: () -> Unit,
)

// Части одного значения через точку: «1920 × 1080 · 12 Мбит/с»; null пропускаются, нет ни одной — null
internal fun filePropertyParts(vararg parts: String?): String? =
    parts.filterNotNull().joinToString(" · ").ifEmpty { null }

// Строка «подпись — значение» без рамки: подпись мелко сверху, значение под ней (переносится), под ним —
// supportingText, ниже — errorText цветом ошибки (предупреждение: «поверх не установится», «не совпадает»). Справа до
// двух кнопок-значков: action, затем копирование copyText (null — кнопки нет). onClick — переход на страницу:
// нажимается вся строка, справа стрелка; только у строк без кнопок, скрытых действий у строки нет. isMonospace — для
// хешей: так легче сверять. maxLines — для длинного текста из файла (лицензия шрифта): дальше «…», целиком — копированием.
// text null — значение ещё грузится: на его месте заготовка ширины skeletonWidth (MftlrsSkeletonText), строка той же
// высоты, что с одной строкой значения
@Composable
internal fun FilePropertyItem(
    label: String,
    text: String?,
    copyText: String? = null,
    supportingText: String? = null,
    errorText: String? = null,
    isMonospace: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    action: FilePropertyAction? = null,
    skeletonWidth: Dp = DEFAULT_SKELETON_WIDTH,
    onClick: (() -> Unit)? = null,
) {
    val hasButtons = copyText != null || action != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(
                start = MFTLRS_SIDE_PADDING,
                end = if (hasButtons) MFTLRS_SIDE_PADDING - ICON_BUTTON_INSET else MFTLRS_SIDE_PADDING,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = MFTLRS_ROW_VERTICAL_PADDING),
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (text == null) {
                MftlrsSkeletonText(skeletonWidth)
            } else {
                Text(
                    text = text,
                    style = if (isMonospace) {
                        MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                    overflow = TextOverflow.Ellipsis,
                    maxLines = maxLines,
                )
            }
            supportingText?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            errorText?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (hasButtons) {
            Spacer(Modifier.width(MFTLRS_ICON_TEXT_GAP - ICON_BUTTON_INSET))
            action?.let {
                MftlrsIconButton(onClick = it.onClick, label = it.contentDescription) {
                    Icon(
                        painter = painterResource(it.iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            copyText?.let { MftlrsCopyButton(it) }
        } else if (onClick != null) {
            MftlrsNavigationArrow()
        }
    }
}

@PreviewLightDark
@Composable
private fun FilePropertyItemPreview() {
    PagePreview(title = "Properties", isDialog = false) {
        Column {
            FilePropertyItem("Name", "IMG_20261130_181502.jpg", copyText = "IMG_20261130_181502.jpg")
            FilePropertyItem(
                label = "Parent directory",
                text = "/storage/emulated/0/DCIM/Camera/2026/november/very_long_directory_name",
                copyText = "/storage/emulated/0/DCIM/Camera/2026/november/very_long_directory_name",
            )
            FilePropertyItem("Size", "2.4 MB (2,516,582 bytes)")
            FilePropertyItem(
                label = "SHA-256",
                text = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
                copyText = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
                isMonospace = true,
            )
            FilePropertyItem("Owner", "u0_a123 (10123)", onClick = {})
            FilePropertyItem(
                label = "Symbolic link target",
                text = "/storage/emulated/0/Download/target.txt",
                copyText = "/storage/emulated/0/Download/target.txt",
                supportingText = "Written as ../Download/target.txt",
            )
        }
    }
}
