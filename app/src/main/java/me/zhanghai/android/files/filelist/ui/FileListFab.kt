/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsTooltip
import me.zhanghai.android.files.ui.compose.MovedPressGuard
import me.zhanghai.android.files.ui.compose.consumeTouches
import me.zhanghai.android.files.ui.compose.guardPressesAfterMove
import me.zhanghai.android.files.ui.compose.mftlrsPressedColor
import me.zhanghai.android.files.ui.theme.MFTLRS_ELEVATION_FLOATING
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

// FAB главного экрана: открывает нижнюю панель мест. Пустое место слоя не забирает касания: список под ним работает.
// Уходит, движется или встала на место меньше 0,3 с назад (съехала под палец после «Вставить») — нажатий не принимает
@Composable
internal fun FileListFab(
    visible: Boolean,
    bottomPadding: Dp, // над нижней панелью или панелью навигации
    endPadding: Dp, // панель навигации справа (ландшафт)
    onClick: () -> Unit,
) {
    val pressGuard = remember { MovedPressGuard() }

    Box(modifier = Modifier.fillMaxSize()) {
        // Без fadeIn/fadeOut: их прозрачность рисует FAB в буфер по его размеру, тень обрезана до конца анимации
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = MFTLRS_SIDE_PADDING + endPadding, // как строки списка
                    bottom = dimensionResource(R.dimen.screen_edge_margin) + bottomPadding,
                )
                .guardPressesAfterMove(pressGuard)
                .then(if (visible) Modifier else Modifier.consumeTouches()),
            enter = scaleIn(),
            exit = scaleOut(),
        ) {
            val alpha = transition.animateFloat(
                transitionSpec = { spring(stiffness = Spring.StiffnessMediumLow) }, // как у scaleIn/scaleOut
                label = "fabAlpha",
            ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
            val interactionSource = remember { MutableInteractionSource() }
            val label = stringResource(R.string.places_panel)

            MftlrsTooltip(label) {
                FloatingActionButton(
                    onClick = onClick,
                    modifier = Modifier
                        .testTag("navigationFab")
                        .graphicsLayer {
                            this.alpha = alpha.value
                            compositingStrategy = CompositingStrategy.ModulateAlpha // без буфера: тень не обрезается
                        },
                    containerColor = mftlrsPressedColor(MaterialTheme.colorScheme.secondaryContainer, interactionSource),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = MFTLRS_ELEVATION_FLOATING,
                        pressedElevation = MFTLRS_ELEVATION_FLOATING,
                        focusedElevation = MFTLRS_ELEVATION_FLOATING,
                        hoveredElevation = MFTLRS_ELEVATION_FLOATING,
                    ),
                    interactionSource = interactionSource,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.menu_icon_control_normal_24dp),
                        contentDescription = label,
                    )
                }
            }
        }
    }
}
