/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkCompatibilityTest {
    @Test
    fun version_comparison() {
        assertEquals(ApkVersionComparison.NEWER, compareApkVersion(126, 125))
        assertEquals(ApkVersionComparison.SAME, compareApkVersion(125, 125))
        assertEquals(ApkVersionComparison.OLDER, compareApkVersion(124, 125))
    }

    @Test
    fun signature_sameKeyOrRotated() {
        assertTrue(isApkSignatureCompatible(listOf("A"), emptyList(), listOf("A")))
        assertTrue(isApkSignatureCompatible(listOf("B"), listOf("A"), listOf("A")))
        assertFalse(isApkSignatureCompatible(listOf("B"), emptyList(), listOf("A")))
    }

    @Test
    fun signature_unsignedFileOrUnknownInstalled() {
        assertFalse(isApkSignatureCompatible(emptyList(), emptyList(), listOf("A")))
        assertTrue(isApkSignatureCompatible(listOf("A"), emptyList(), emptyList()))
    }

    @Test
    fun abis_fromLibEntriesInOrder() {
        val entries = sequenceOf(
            "AndroidManifest.xml",
            "lib/x86/libfoo.so",
            "lib/arm64-v8a/libfoo.so",
            "lib/arm64-v8a/libbar.so",
            "lib/armeabi-v7a/libfoo.so",
            "lib/",
            "assets/lib/x86_64/libfoo.so",
        )
        assertEquals(listOf("arm64-v8a", "armeabi-v7a", "x86"), apkAbis(entries))
    }

    @Test
    fun abis_supported() {
        assertTrue(isAbiSupported(emptyList(), listOf("arm64-v8a")))
        assertTrue(isAbiSupported(listOf("armeabi-v7a"), listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertFalse(isAbiSupported(listOf("x86_64"), listOf("arm64-v8a")))
    }
}
