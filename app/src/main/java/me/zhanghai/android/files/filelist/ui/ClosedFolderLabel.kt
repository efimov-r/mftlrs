/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.ui.page.closedFolderTitle
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ClosedFolderProblem
import me.zhanghai.android.files.provider.root.ClosedFolderState
import me.zhanghai.android.files.ui.compose.mftlrsPressedColor
import me.zhanghai.android.files.ui.theme.MftlrsTheme

private val LABEL_HEIGHT = 24.dp
private val LABEL_CORNER = 12.dp
private val DOT_SIZE = 8.dp
private val PROBLEM_ICON_SIZE = 14.dp

// Метка «Shizuku» или «Root» справа в ряду крошек (владелец, 2026-12-31, по макетам): каким путём открываются закрытые
// папки и работает ли он. Видна во всей локальной памяти, а не только в закрытых папках. Зелёная с точкой — работает,
// красная с «!» — нет, серая — ещё не известно. Место для нажатия — вся высота ряда
@Composable
internal fun ClosedFolderLabel(state: ClosedFolderState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val colorScheme = MaterialTheme.colorScheme
    val color = when {
        state.problem != null -> colorScheme.errorContainer
        state.isWorking -> colorScheme.primaryContainer
        else -> colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        state.problem != null -> colorScheme.onErrorContainer
        state.isWorking -> colorScheme.onPrimaryContainer
        else -> colorScheme.onSurfaceVariant
    }
    val description = closedFolderTitle(state) // цвет TalkBack не прочтёт

    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description }
            .padding(start = 8.dp, end = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(LABEL_HEIGHT)
                .background(mftlrsPressedColor(color, interactionSource), RoundedCornerShape(LABEL_CORNER))
                .padding(start = 7.dp, end = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.problem != null) {
                Icon(
                    painter = painterResource(R.drawable.problem_badge_icon_18dp),
                    contentDescription = null,
                    modifier = Modifier.size(PROBLEM_ICON_SIZE),
                    tint = colorScheme.error,
                )
            } else {
                val dotColor = if (state.isWorking) colorScheme.primary else contentColor
                Box(modifier = Modifier.size(DOT_SIZE).background(dotColor, CircleShape))
            }
            Text(
                text = closedFolderAccessName(state.access),
                color = contentColor,
                maxLines = 1,
                style = MaterialTheme.typography.labelMedium, // 12sp, medium
            )
        }
    }
}

@Composable
private fun closedFolderAccessName(access: ClosedFolderAccess): String =
    stringResource(if (access == ClosedFolderAccess.ROOT) R.string.closed_folders_root else R.string.closed_folders_shizuku)

// Папка в памяти телефона, на карте или флешке, в том числе внутри архива оттуда: на серверах метки нет
internal val Path.isInLocalMemory: Boolean
    get() = generateSequence(this) { path -> if (path.isArchivePath) path.archiveFile else null }.last().isLinuxPath

@PreviewLightDark
@Composable
private fun ClosedFolderLabelPreview() {
    MftlrsTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(modifier = Modifier.height(36.dp)) {
                ClosedFolderLabel(ClosedFolderState(ClosedFolderAccess.SHIZUKU, isWorking = true), {})
                ClosedFolderLabel(
                    ClosedFolderState(ClosedFolderAccess.SHIZUKU, problem = ClosedFolderProblem.SHIZUKU_STOPPED), {}
                )
                ClosedFolderLabel(ClosedFolderState(ClosedFolderAccess.ROOT), {})
            }
        }
    }
}
