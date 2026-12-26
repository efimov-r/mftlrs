/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentTreeTest {
    // Имя, пока приложение не ответило
    @Test
    fun documentIdToName_lastPartOfPath() {
        assertEquals("Music", documentIdToName("primary:Music"))
        assertEquals("Camera", documentIdToName("1A2B-3C4D:DCIM/Camera"))
        assertEquals("home", documentIdToName("/data/data/com.termux/files/home"))
    }

    @Test
    fun documentIdToName_notPath_asIs() {
        assertEquals("acc=1;doc=42", documentIdToName("acc=1;doc=42"))
        assertEquals("home:", documentIdToName("home:"))
    }
}
