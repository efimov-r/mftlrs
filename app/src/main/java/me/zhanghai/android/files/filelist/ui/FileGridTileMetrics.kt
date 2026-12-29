/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R

internal const val GRID_THUMBNAIL_ASPECT_RATIO = 1.78f

// Значок приложения у APK — крупнее значка типа (large_icon_size): вокруг него свои поля, видно около 70 %
internal val GRID_APP_ICON_SIZE = 64.dp

/**
 * Размеры плитки сетки — одни у самой плитки (`FileGridItemContent`) и её заготовки (`FileListSkeleton`): список встаёт
 * ровно на место заготовок на телефоне, планшете и с крупным шрифтом. Высота подписи постоянная, и у папки, где второй
 * строки нет: ряды одной высоты — на этом считает быстрая прокрутка (`MftlrsFastScrollbar`)
 */
internal class FileGridTileMetrics(
    val edge: Dp, // от края плитки до превью: слева, сверху и справа
    val nameStyle: TextStyle,
    val nameHeight: Dp,
    val descriptionStyle: TextStyle,
    val descriptionHeight: Dp,
    val bottom: Dp,
) {
    val captionTop = 8.dp // от превью до имени
}

@Composable
internal fun fileGridTileMetrics(): FileGridTileMetrics {
    val density = LocalDensity.current
    val nameStyle = MaterialTheme.typography.bodyMedium
    val descriptionStyle = MaterialTheme.typography.bodySmall
    return FileGridTileMetrics(
        edge = dimensionResource(R.dimen.screen_edge_margin),
        nameStyle = nameStyle,
        nameHeight = density.lineHeight(nameStyle),
        descriptionStyle = descriptionStyle,
        descriptionHeight = density.lineHeight(descriptionStyle),
        bottom = dimensionResource(R.dimen.screen_edge_margin_minus_8dp),
    )
}

// Высота строки — от кегля: крупный шрифт система увеличивает нелинейно, и Compose берёт отношение высоты строки к кеглю
private fun Density.lineHeight(style: TextStyle): Dp =
    style.fontSize.toDp() * (style.lineHeight.value / style.fontSize.value)
