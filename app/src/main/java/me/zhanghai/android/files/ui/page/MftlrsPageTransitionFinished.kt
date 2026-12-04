/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

// false, пока страница выезжает: тяжёлый список собирается после сдвига, а не в его первом кадре — анимация не
// дёргается (владелец и группа, разрешения APK, кодировки архивов)
@Composable
fun rememberIsMftlrsPageTransitionFinished(): Boolean {
    var isFinished by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(PAGE_TRANSITION_MILLIS.toLong())
        isFinished = true
    }
    return isFinished
}
