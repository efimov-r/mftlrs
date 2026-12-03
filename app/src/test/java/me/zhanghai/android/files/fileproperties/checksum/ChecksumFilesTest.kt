/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.checksum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumFilesTest {
    private val sha256 = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
    private val md5 = "098f6bcd4621d373cade4e832627b4f6"

    @Test
    fun names_singleFileFirst() {
        val names = checksumFileNames("app.apk")
        assertEquals(ChecksumFileName("app.apk.sha256", true), names.first())
        assertTrue(ChecksumFileName("SHA256SUMS", false) in names)
    }

    @Test
    fun gnu_textAndBinaryModes() {
        val content = "$md5  other.iso\n${sha256.uppercase()} *app.apk\n"
        assertEquals(
            ExpectedChecksum(ChecksumAlgorithm.SHA256, sha256),
            parseChecksumFile(content, "app.apk", isSingleFile = false),
        )
    }

    @Test
    fun gnu_singleSpaceAndDotSlash() {
        assertEquals(
            ExpectedChecksum(ChecksumAlgorithm.MD5, md5),
            parseChecksumFile("$md5 ./app.apk", "app.apk", isSingleFile = false),
        )
    }

    @Test
    fun bsd_algorithmByName() {
        assertEquals(
            ExpectedChecksum(ChecksumAlgorithm.SHA256, sha256),
            parseChecksumFile("SHA256 (app.apk) = $sha256", "app.apk", isSingleFile = false),
        )
        // Длина не совпала с названием — строка не про сумму
        assertNull(parseChecksumFile("SHA256 (app.apk) = $md5", "app.apk", isSingleFile = false))
    }

    @Test
    fun list_otherFileOrSubfolderIsNull() {
        assertNull(parseChecksumFile("$sha256  other.apk", "app.apk", isSingleFile = false))
        assertNull(parseChecksumFile("$sha256  sub/app.apk", "app.apk", isSingleFile = false))
    }

    @Test
    fun singleFile_bareHashOrPathOrOtherName() {
        val expected = ExpectedChecksum(ChecksumAlgorithm.SHA256, sha256)
        assertEquals(expected, parseChecksumFile("﻿$sha256\r\n", "app.apk", isSingleFile = true))
        assertEquals(expected, parseChecksumFile("$sha256  /home/user/app.apk", "app.apk", isSingleFile = true))
        assertEquals(expected, parseChecksumFile("$sha256  app-renamed.apk", "app.apk", isSingleFile = true))
    }

    @Test
    fun commentsAndGarbageAreSkipped() {
        assertNull(parseChecksumFile("# comment\nnot a checksum\n", "app.apk", isSingleFile = true))
        assertNull(parseChecksumFile("$sha256", "app.apk", isSingleFile = false))
    }
}
