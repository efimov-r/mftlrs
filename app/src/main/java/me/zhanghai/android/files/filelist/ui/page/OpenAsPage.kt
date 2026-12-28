/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsTextRow
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.ParcelableParceler

// «Открыть как…»: чем считать файл; выбранный тип открывает системный выбор приложения. Из меню файла и по тапу, когда
// тип файла неизвестен или открыть его нечем
@Parcelize
internal data class OpenAsPage(
    val path: @WriteWith<ParcelableParceler> Path, // файл в архиве — до распаковки; открыть нечем — распакованная копия
    val uri: Uri?, // уже известный адрес: у файла из папки другого приложения искать его заново долго
    val hasApp: Boolean = true, // false — приложения для файла нет, об этом строка под именем
) : MftlrsPage {
    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    @Composable
    override fun title(): String = stringResource(R.string.file_open_as_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current

        OpenAsPageContent(
            name = path.name,
            hasApp = hasApp,
            onOpenAs = { type ->
                close()
                screen.openFileAs(path, uri, type.mimeType)
            },
        )
    }
}

private enum class OpenAsType(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    val mimeType: MimeType,
) {
    TEXT(R.string.file_open_as_type_text, R.drawable.text_file_icon_white_24dp, MimeType.TEXT_PLAIN),
    IMAGE(R.string.file_open_as_type_image, R.drawable.image_icon_white_24dp, MimeType.IMAGE_ANY),
    AUDIO(R.string.file_open_as_type_audio, R.drawable.audio_icon_white_24dp, "audio/*".asMimeType()),
    VIDEO(R.string.file_open_as_type_video, R.drawable.video_icon_white_24dp, "video/*".asMimeType()),
    ARCHIVE( // docx, epub, apk внутри — zip
        R.string.file_open_as_type_archive, R.drawable.archive_icon_control_normal_24dp, "application/zip".asMimeType(),
    ),
    ANY(R.string.file_open_as_type_any, R.drawable.file_icon_white_24dp, MimeType.ANY),
}

@Composable
private fun OpenAsPageContent(name: String, hasApp: Boolean, onOpenAs: (OpenAsType) -> Unit) {
    Column {
        Column(
            modifier = Modifier.padding(start = MFTLRS_SIDE_PADDING, end = MFTLRS_SIDE_PADDING, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = name,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!hasApp) {
                Text(
                    text = stringResource(R.string.file_open_as_no_app),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        OpenAsType.entries.forEach { type ->
            MftlrsTextRow(
                text = stringResource(type.titleRes),
                onClick = { onOpenAs(type) },
                leading = {
                    Icon(
                        painter = painterResource(type.iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun OpenAsPageSheetPreview() {
    PagePreview(title = stringResource(R.string.file_open_as_title), isDialog = false) {
        OpenAsPageContent(name = "film.srt", hasApp = true, onOpenAs = {})
    }
}

@PreviewLightDark
@Composable
private fun OpenAsPageNoAppPreview() {
    PagePreview(
        title = stringResource(R.string.file_open_as_title),
        isDialog = true,
        width = MFTLRS_QUESTION_DIALOG_WIDTH,
    ) {
        OpenAsPageContent(name = "Отчёт за год.docx", hasApp = false, onOpenAs = {})
    }
}
