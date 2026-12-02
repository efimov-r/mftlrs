/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.compose.MftlrsStatefulContent
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.copyText
import me.zhanghai.android.files.util.showToast

// Место под вкладкой, куда уходит её прокрутка: панель навигации под панелью снизу (FilePropertiesPage)
internal val LocalFilePropertiesBottomPadding = compositionLocalOf { 0.dp }

// Кнопка-значок 48 dp у правого края: значок — на линии отступа окна
private val ICON_BUTTON_INSET = 12.dp

// Вкладка «Свойств», была FilePropertiesTabFragment: загрузка и ошибка по центру, пока данных нет;
// с данными — строки content, ошибка — тостом. Обновления свайпом нет (todo.md).
// Отступов по бокам у вкладки нет: строки FilePropertyItem подсвечиваются во всю ширину, остальное
// (кнопки, поле) ставит MFTLRS_SIDE_PADDING само
@Composable
internal fun <T> FilePropertiesTab(
    stateful: Stateful<T>?,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val value = stateful?.value
    val context = LocalContext.current
    val bottomPadding = LocalFilePropertiesBottomPadding.current

    LaunchedEffect(stateful) {
        if (stateful !is Failure) return@LaunchedEffect
        stateful.throwable.printStackTrace()
        if (value != null) context.showToast(stateful.throwable.toString())
    }

    MftlrsStatefulContent(stateful) { value ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 8.dp + bottomPadding),
        ) {
            content(value)
        }
    }
}

// Строка «подпись — значение» без рамки: подпись мелко сверху, значение под ней (переносится), под ним —
// supportingText. copyText — справа кнопка копирования этой строки (null — кнопки нет); onClick — нажимается
// вся строка, справа стрелка (если нет кнопки копирования). isMonospace — для хешей: так легче сверять
@Composable
internal fun FilePropertyItem(
    label: String,
    text: String,
    copyText: String? = null,
    supportingText: String? = null,
    isMonospace: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val hasCopy = copyText != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(
                start = MFTLRS_SIDE_PADDING,
                end = if (hasCopy) MFTLRS_SIDE_PADDING - ICON_BUTTON_INSET else MFTLRS_SIDE_PADDING,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = text,
                style = if (isMonospace) {
                    MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)
                } else {
                    MaterialTheme.typography.bodyLarge
                },
            )
            supportingText?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (copyText != null) {
            Spacer(Modifier.width(MFTLRS_ICON_TEXT_GAP - ICON_BUTTON_INSET))
            CopyButton(copyText)
        } else if (onClick != null) {
            Icon(
                painter = painterResource(R.drawable.chevron_right_icon_control_normal_24dp),
                contentDescription = null,
                modifier = Modifier.padding(start = MFTLRS_ICON_TEXT_GAP),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Копирование строки; после нажатия значок на секунду — галочка: системная плашка буфера есть не на всех
// прошивках, тост — только до Android 13
@Composable
private fun CopyButton(text: String) {
    val context = LocalContext.current
    var copyCount by remember { mutableIntStateOf(0) }
    var isCopied by remember { mutableStateOf(false) }

    LaunchedEffect(copyCount) {
        if (copyCount == 0) return@LaunchedEffect
        isCopied = true
        delay(COPIED_DURATION_MILLIS)
        isCopied = false
    }

    MftlrsIconButton(
        onClick = {
            clipboardManager.copyText(text, context)
            ++copyCount // повторное нажатие продлевает галочку
        },
    ) {
        Crossfade(targetState = isCopied, label = "copied") { isCopied ->
            Icon(
                painter = painterResource(
                    if (isCopied) R.drawable.check_icon_control_normal_24dp else R.drawable.copy_icon_control_normal_24dp
                ),
                contentDescription = stringResource(android.R.string.copy),
                tint = if (isCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val COPIED_DURATION_MILLIS = 1000L

// Поле-список в окне изменения режима (набор битов): рамка, подпись на ней, стрелка вниз; нажимается целиком
@Composable
internal fun FilePropertyDropdownField(label: String, text: String, onClick: () -> Unit) {
    Box {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            modifier = Modifier.fillMaxWidth(),
            readOnly = true,
            label = { Text(label) },
            trailingIcon = {
                Icon(painterResource(com.google.android.material.R.drawable.mtrl_ic_arrow_drop_down), null)
            },
            textStyle = MaterialTheme.typography.bodyLarge,
        )
        Box(
            Modifier
                .matchParentSize()
                .padding(top = 8.dp) // над рамкой — место подписи
                .clip(OutlinedTextFieldDefaults.shape)
                .clickable(role = Role.Button, onClick = onClick),
        )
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
