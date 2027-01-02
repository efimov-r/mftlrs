/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import android.os.ParcelFileDescriptor.MODE_APPEND
import android.os.ParcelFileDescriptor.MODE_CREATE
import android.os.ParcelFileDescriptor.MODE_READ_ONLY
import android.os.ParcelFileDescriptor.MODE_READ_WRITE
import android.os.ParcelFileDescriptor.MODE_TRUNCATE
import android.os.ParcelFileDescriptor.MODE_WRITE_ONLY
import org.junit.Assert.assertEquals
import org.junit.Test

// Числа — как из ParcelFileDescriptor.parseMode: «w» — WRITE_ONLY и CREATE, «t» — ещё TRUNCATE, «a» — ещё APPEND
class PathFileDescriptorTest {
    @Test
    fun writeOnly_replacesFile() {
        assertEquals(MODE_WRITE_ONLY or MODE_CREATE or MODE_TRUNCATE, (MODE_WRITE_ONLY or MODE_CREATE).withTruncation())
    }

    @Test
    fun otherModes_stay() {
        val modes = listOf(
            MODE_READ_ONLY,
            MODE_WRITE_ONLY or MODE_CREATE or MODE_TRUNCATE,
            MODE_WRITE_ONLY or MODE_CREATE or MODE_APPEND,
            MODE_READ_WRITE or MODE_CREATE, // приложение правит часть файла: остальное должно остаться
            MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE,
        )

        modes.forEach { assertEquals(it, it.withTruncation()) }
    }
}
