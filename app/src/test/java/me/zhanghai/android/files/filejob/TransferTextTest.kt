/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import org.junit.Assert.assertEquals
import org.junit.Test

class TransferTextTest {
    @Test
    fun sameUnit_saidOnce() {
        assertEquals("73", TransferText.dropSharedUnit("73 МБ", "154 МБ"))
        assertEquals("3,8", TransferText.dropSharedUnit("3,8 GB", "12 GB"))
    }

    @Test
    fun sameDigitsBeforeUnit_onlyUnitDropped() {
        assertEquals("53", TransferText.dropSharedUnit("53 MB", "153 MB"))
        assertEquals("1.5", TransferText.dropSharedUnit("1.5 kB", "11.5 kB"))
    }

    @Test
    fun differentUnits_kept() {
        assertEquals("900 MB", TransferText.dropSharedUnit("900 MB", "1.2 GB"))
        // "B" is shared, but the units are "B" and "MB".
        assertEquals("0 B", TransferText.dropSharedUnit("0 B", "154 MB"))
        assertEquals("0 Б", TransferText.dropSharedUnit("0 Б", "154 МБ"))
    }

    @Test
    fun noBreakSpaceBeforeUnit_saidOnce() {
        assertEquals("73", TransferText.dropSharedUnit("73 Mo", "154 Mo"))
        assertEquals("73", TransferText.dropSharedUnit("73 Mo", "154 Mo"))
    }

    @Test
    fun unitBeforeNumber_kept() {
        assertEquals("MB 73", TransferText.dropSharedUnit("MB 73", "MB 154"))
    }

    @Test
    fun join_wrapsOnlyAfterSeparator() {
        assertEquals(
            "3,8 МБ/с · ещё 2 мин",
            TransferText.join(listOf("3,8 МБ/с", "ещё 2 мин"))
        )
        assertEquals("", TransferText.join(emptyList()))
    }
}
