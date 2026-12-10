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

    fun navigateToRoot(path: Path) {
        val oldTrailData = value
        value = oldTrailData?.navigateToRoot(path) ?: TrailData.of(path)
    }

    fun resetTo(path: Path) {
        value = TrailData.of(path)
    }

    fun replaceFileWithParent(): Boolean {
        val oldTrailData = value ?: return false
        val trailData = oldTrailData.replaceFileWithParent() ?: return false
        value = trailData
        return true
    }

    fun navigateBack(): Boolean {
        val oldTrailData = value ?: return false
        val trailData = oldTrailData.navigateBack() ?: return false
        value = trailData
        return true
    }

    fun reload() {
        value = value
    }
}
