/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.util.LruCache
import coil.request.SuccessResult
import me.zhanghai.android.files.fileproperties.image.SamsungShot

// Какой камерой и с каким зумом снято фото, по ключу миниатюры (PathAttributesKeyer). PathAttributesFetcher узнаёт это до
// декодирования, из того же потока, — к показу миниатюры уже известно. Помнится отдельно: миниатюра из памяти приходит
// без чтения файла
internal object ThumbnailCameras {
    // Миниатюр в памяти помещается намного меньше: камера не забудется раньше своей миниатюры
    private const val MAX_COUNT = 5000

    private val shots = LruCache<String, SamsungShot>(MAX_COUNT)

    fun put(key: String, shot: SamsungShot) {
        shots.put(key, shot)
    }

    fun get(result: SuccessResult): SamsungShot? = result.memoryCacheKey?.let { shots[it.key] }
}
