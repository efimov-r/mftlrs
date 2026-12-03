/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.compat

import android.media.MediaMetadataRetriever
import kotlin.reflect.KClass

// Публичная с API 31, работает с API 29
val KClass<MediaMetadataRetriever>.METADATA_KEY_SAMPLERATE: Int
    get() = 38

// Публичная с API 31, работает с API 29
val KClass<MediaMetadataRetriever>.METADATA_KEY_BITS_PER_SAMPLE: Int
    get() = 39
