package me.zhanghai.android.files.util

import android.os.storage.StorageVolume

val StorageVolume.isMounted: Boolean
    get() = directory != null
