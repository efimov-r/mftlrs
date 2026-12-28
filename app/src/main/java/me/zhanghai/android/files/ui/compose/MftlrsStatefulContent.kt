/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.errorText
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Stateful

private val log = Logger("Load")

private val MESSAGE_MIN_HEIGHT = 64.dp
private const val SPINNER_FADE_MILLIS = 150 // как у крутилки «потянуть вниз»

// Данные из Stateful (читать — rememberMftlrsLoad): есть данные — content (и при повторной загрузке, старые остаются),
// иначе блок: «Пусто» по центру, если isEmpty, или причина ошибки (errorText) — слева цветом ошибки, на месте данных
// (владелец, 2026-12-29). Пока данных нет — пустой блок, ждём дольше 200 мс — крутилка; она держится не меньше 0,5 с и
// гаснет, данные под ней проявляются (LoadSpinnerTiming). isDeferred — блок пуст и не ждёт: страница строит тяжёлый
// список после своего сдвига, крутилка посреди сдвига задержала бы готовый. horizontalPadding = 0 — где отступ окна уже
// есть (MftlrsChoice)
@Composable
fun <T> MftlrsStatefulContent(
    stateful: Stateful<T>?,
    modifier: Modifier = Modifier,
    isEmpty: (T) -> Boolean = { false },
    isDeferred: Boolean = false,
    horizontalPadding: Dp = MFTLRS_SIDE_PADDING,
    content: @Composable (T) -> Unit,
) {
    val value = stateful?.value
    val isReady = !isDeferred && (value != null || stateful is Failure)
    val isSpinnerShown = rememberIsLoadSpinnerShown(isWaiting = !isDeferred && !isReady)
    val spinnerAlpha = animateFloatAsState(
        targetValue = if (isSpinnerShown) 1f else 0f,
        animationSpec = if (isSpinnerShown) snap() else tween(SPINNER_FADE_MILLIS),
        label = "spinnerAlpha",
    )
    val isSpinnerDrawn by remember { derivedStateOf { spinnerAlpha.value > 0f } }
    val underSpinner = Modifier.graphicsLayer { alpha = 1f - spinnerAlpha.value } // крутилка гаснет — проявляются
    val isShown = isReady && !isSpinnerShown

    Box(modifier, propagateMinConstraints = true) {
        if (isShown && value != null && !isEmpty(value)) {
            Box(underSpinner, propagateMinConstraints = true) { content(value) }
        } else {
            MessageBox(horizontalPadding, underSpinner) {
                when {
                    !isShown -> Unit
                    value != null -> Text(stringResource(R.string.empty), style = MaterialTheme.typography.bodyLarge)
                    stateful is Failure ->
                        Text(
                            text = stateful.throwable.errorText(LocalContext.current),
                            modifier = Modifier.align(Alignment.CenterStart),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                }
            }
        }
        if (isSpinnerShown || isSpinnerDrawn) { // показана — сразу, без кадра на анимацию прозрачности
            val description = stringResource(R.string.loading)
            val fade = Modifier.graphicsLayer { alpha = if (isSpinnerShown) 1f else spinnerAlpha.value }
            MessageBox(horizontalPadding, fade) {
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = description })
            }
        }
    }
}

// Блок без данных: крутилка, ошибка, «Пусто»; у крутилки свой блок поверх — тот же экземпляр, пока она гаснет
@Composable
private fun MessageBox(horizontalPadding: Dp, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MESSAGE_MIN_HEIGHT)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun rememberIsLoadSpinnerShown(isWaiting: Boolean): Boolean {
    val timing = remember { LoadSpinnerTiming() }
    var isShown by remember { mutableStateOf(false) }

    LaunchedEffect(isWaiting) {
        while (true) {
            val nextMillis = timing.update(isWaiting, SystemClock.uptimeMillis())
            if (timing.isSpinnerShown != isShown) {
                isShown = timing.isSpinnerShown
                log.d { if (isShown) "Крутилка блока: показана" else "Крутилка блока: скрыта" }
            }
            delay(nextMillis ?: break)
        }
    }
    return isShown
}
