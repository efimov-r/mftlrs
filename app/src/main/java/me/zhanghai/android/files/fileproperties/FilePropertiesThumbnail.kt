/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.contentPath
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.supportsThumbnail

// Размер как у иконки APK, которую PathAttributesFetcher грузит для крупных превью (LARGE_APP_ICON_SIZE_DP)
private val THUMBNAIL_SIZE = 96.dp

// Миниатюра над общими полями — та же, что в списке (Coil, PathAttributesFetcher): картинка, обложка или кадр видео,
// обложка аудио, первая страница PDF — квадратом со скруглёнными углами; APK — иконка приложения целиком. Пока грузится —
// место занято, поля не прыгают; не загрузилась — блок убирается; у файла без миниатюры блока нет. У ссылки — цель
@Composable
internal fun FilePropertiesThumbnail(file: FileItem) {
    if (!file.supportsThumbnail) return
    val model = remember(file) { file.contentPath to file.attributes } // ключ Coil — путь и время изменения
    var isFailed by remember(model) { mutableStateOf(false) }
    if (isFailed) return

    val isApk = file.mimeType.isApk
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            imageLoader = LocalContext.current.imageLoader,
            modifier = Modifier
                .size(THUMBNAIL_SIZE)
                .then(if (isApk) Modifier else Modifier.clip(MaterialTheme.shapes.small)),
            placeholder = if (isApk) null else ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = if (isApk) ContentScale.Fit else ContentScale.Crop,
            onError = { isFailed = true },
        )
    }
}
