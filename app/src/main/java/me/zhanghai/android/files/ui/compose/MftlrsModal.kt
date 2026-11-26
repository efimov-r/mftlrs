/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.Insets

// Наибольшая ширина окна по центру (как у BasicAlertDialog): окна с полями и кнопками в ряд
val MFTLRS_DIALOG_WIDTH = 560.dp

private val DIALOG_MIN_WIDTH = 280.dp // BasicAlertDialog

// Модальное окно по ширине: узкое окно — MftlrsBottomSheet снизу, широкое — диалог по центру (своё окно,
// затемняет всё). Содержимое одно на оба вида и выглядит одинаково: отступы по бокам и снизу ставит само,
// сверху — контейнер (ручка панели или 24 dp диалога). Флаг visible — один на оба: при смене ширины окно
// переезжает, а не закрывается.
// Окно по центру — два режима (isDialogFullScreen):
// - false — системное окно диалога по размеру содержимого, между строкой состояния и панелью навигации; от
//   клавиатуры его двигает система. Размер окна меняется вместе с содержимым: содержимое не анимировать по размеру;
// - true — окно во весь экран, содержимое по центру места над клавиатурой (imePadding). Размер окна не зависит ни от
//   содержимого, ни от клавиатуры: внутри можно анимировать высоту (gotchas.md). Тап мимо содержимого и «Назад»
//   закрывают. Для окон с полем ввода
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MftlrsModal(
    visible: Boolean,
    isWide: Boolean,
    onDismissRequest: () -> Unit,
    windowInsets: Insets, // px, для нижней панели
    // Широкое окно: наименьшая ширина окна по центру (не больше MFTLRS_DIALOG_WIDTH); 0 — по содержимому. Без неё
    // окно по центру с длинным текстом узкое, а в альбомной ориентации телефона системное окно не шире ~320 dp
    dialogMinWidth: Dp = 0.dp,
    isDialogFullScreen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    MftlrsBottomSheet(
        visible = visible && !isWide,
        onDismissRequest = onDismissRequest,
        windowInsets = windowInsets,
        content = content,
    )
    if (!visible || !isWide) return

    val dialogSurface = @Composable { modifier: Modifier ->
        Surface(
            modifier = modifier.widthIn(min = dialogMinWidth),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer, // как у MftlrsBottomSheet
        ) {
            Column(
                modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                content = content,
            )
        }
    }
    if (isDialogFullScreen) {
        val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            // Окно растянуто содержимым на весь экран. Тап мимо Surface — затемнению за ней: соседи по касанию не
            // делятся, а Surface касания забирает
            Box(modifier = Modifier.fillMaxSize()) {
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { currentOnDismissRequest() } },
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    dialogSurface(
                        Modifier.widthIn(
                            min = max(dialogMinWidth, DIALOG_MIN_WIDTH),
                            max = max(dialogMinWidth, MFTLRS_DIALOG_WIDTH),
                        )
                    )
                }
            }
        }
    } else {
        BasicAlertDialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(usePlatformDefaultWidth = dialogMinWidth == 0.dp),
        ) {
            dialogSurface(Modifier)
        }
    }
}
