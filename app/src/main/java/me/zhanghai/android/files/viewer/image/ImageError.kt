/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.ui.compose.MftlrsButton
import me.zhanghai.android.files.ui.compose.MftlrsStatusMessage
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.ui.theme.MftlrsTheme

// Дело в самом файле: он испорчен, такой формат не открыть или его больше нет — повтор ответит тем же
private val FILE_REASONS = setOf(
    FileErrorReason.DAMAGED,
    FileErrorReason.UNSUPPORTED,
    FileErrorReason.ARCHIVE,
    FileErrorReason.NOT_FOUND,
)

// «Повторить» уместно: связь, вход, доступ, накопитель, нехватка памяти — может и пройти
internal fun canRetryImage(error: Throwable): Boolean = error.toFileError().reason !in FILE_REASONS

// Почему картинки нет — вместо неё; onRetry = null — без «Повторить». Экран просмотра всегда тёмный. Без Surface: он
// забирал бы касания, а тап по тексту, как и по картинке, прячет и возвращает панель
@Composable
internal fun ImageError(
    text: String,
    onRetry: (() -> Unit)?,
) {
    MftlrsTheme(darkTheme = true) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            MftlrsStatusMessage(
                text = text,
                modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING),
                action = if (onRetry != null) {
                    { MftlrsButton(onClick = onRetry) { Text(stringResource(R.string.retry)) } }
                } else {
                    null
                },
            )
        }
    }
}

@Preview(name = "Повтор поможет", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ImageErrorRetryPreview() {
    ImageError(text = stringResource(R.string.file_error_connection_lost), onRetry = {})
}

@Preview(name = "Файл испорчен", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ImageErrorPreview() {
    ImageError(text = stringResource(R.string.file_error_damaged), onRetry = null)
}
