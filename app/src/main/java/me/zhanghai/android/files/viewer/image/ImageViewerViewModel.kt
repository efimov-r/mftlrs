/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.Context
import androidx.lifecycle.ViewModel
import java8.nio.file.Path
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.ui.page.MftlrsPageStack

// Удаление картинки — операцией, как на главном экране: в фоне, с окном ошибки и «Повторить», и если просмотр закрыли.
// Что удалено — здесь: пока сервер отвечает, экран могли повернуть
class ImageViewerViewModel : ViewModel() {
    private val _deletedPaths = MutableStateFlow(emptySet<Path>())
    val deletedPaths = _deletedPaths.asStateFlow()

    val questionStack = MftlrsPageStack("imageViewer") // DeleteImagePage; переживает поворот

    fun delete(path: Path, context: Context, windowTaskId: Int) {
        FileJobService.delete(listOf(path), context, windowTaskId) { onDeleted(path) }
    }

    // Не «it + path»: Path — сам Iterable<Path>, «+» добавил бы части пути, а не путь
    internal fun onDeleted(path: Path) {
        _deletedPaths.update { it.plusElement(path) }
    }
}

// Какую картинку показать, когда удалённых в списке нет: ту же, что на экране, а если удалена она — следующую,
// последняя — предыдущую. Пустой список — null
internal fun <T> positionAfterDelete(items: List<T>, position: Int, deletedItems: Set<T>): Int? {
    val remainingCount = items.count { it !in deletedItems }
    if (remainingCount == 0) return null

    val remainingBefore = items.take(position).count { it !in deletedItems }
    return remainingBefore.coerceAtMost(remainingCount - 1)
}
