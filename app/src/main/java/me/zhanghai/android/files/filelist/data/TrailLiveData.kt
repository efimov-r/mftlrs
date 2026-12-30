/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist.data

import android.os.Parcelable
import androidx.lifecycle.LiveData
import java8.nio.file.Path

class TrailLiveData : LiveData<TrailData>() {
    fun navigateTo(lastState: Parcelable, path: Path, isEntry: Boolean = false) {
        val oldTrailData = value
        if (oldTrailData == null) {
            resetTo(path)
            return
        }
        value = oldTrailData.navigateTo(lastState, path, isEntry)
    }

    fun jumpTo(lastState: Parcelable, path: Path, search: JumpSearch? = null) {
        val oldTrailData = value
        if (oldTrailData == null) {
            resetTo(path)
            return
        }
        value = oldTrailData.jumpTo(lastState, path, search)
    }

    fun navigateToRoot(lastState: Parcelable, path: Path) {
        val oldTrailData = value
        value = oldTrailData?.navigateToRoot(path, lastState) ?: TrailData.of(path)
    }

    // exitsAtStart — окно открыто ради папки: в начальной папке «Назад» — выход (TrailData)
    fun resetTo(path: Path, exitsAtStart: Boolean = value?.exitsAtStart ?: false) {
        value = TrailData.of(path, exitsAtStart)
    }

    fun replaceFileWithParent(): Boolean {
        val oldTrailData = value ?: return false
        val trailData = oldTrailData.replaceFileWithParent() ?: return false
        value = trailData
        return true
    }

    fun replacePaths(lastState: Parcelable, newPath: (Path) -> Path) {
        value = value?.replacePaths(lastState, newPath) ?: return
    }

    fun navigateBack(): Boolean {
        val oldTrailData = value ?: return false
        val trailData = oldTrailData.navigateBack() ?: return false
        value = trailData
        return true
    }
}
