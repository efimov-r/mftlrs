/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileSystemLoopException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.filelist.accessDeniedLink
import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.filelist.brokenLink
import me.zhanghai.android.files.filelist.file
import me.zhanghai.android.files.filelist.fileItem
import me.zhanghai.android.files.filelist.link
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.provider.archive.ArchiveSymbolicLinkOutsideException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolicLinksTest {
    @Test
    fun relativeTarget_resolvedFromLinkDirectory() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("target.txt")

        assertEquals(linuxPath("/data/test/target.txt"), target)
    }

    @Test
    fun relativeTargetWithParent_normalized() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("../other/a/b/dir")

        assertEquals(linuxPath("/data/other/a/b/dir"), target)
    }

    @Test
    fun linksByStorageType() {
        assertTrue(linuxPath("/storage/emulated/0/Download").supportsSymbolicLinks) // папку проверит создание
        assertFalse(archivePath("/d/a.zip", "x").supportsSymbolicLinks)
    }

    @Test
    fun relativizeNewLinkTarget() {
        val directory = linuxPath("/data/test")

        assertEquals("target.txt", directory.relativizeSymbolicLinkTarget(linuxPath("/data/test/target.txt")))
        assertEquals("../media/photos/a.png", directory.relativizeSymbolicLinkTarget(linuxPath("/data/media/photos/a.png")))
        assertEquals(".", directory.relativizeSymbolicLinkTarget(directory))
    }

    // Цель из поля «Цель»: абсолютная — как есть, относительная — от папки ссылки, с «..»; пусто и NUL — нет цели
    @Test
    fun targetInput_parsed() {
        val directory = linuxPath("/data/test")

        assertEquals(linuxPath("/storage/x.png"), directory.parseSymbolicLinkTargetInput("/storage/x.png"))
        assertEquals(linuxPath("/data/test/a/b"), directory.parseSymbolicLinkTargetInput("a/b/"))
        assertEquals(linuxPath("/data/media/a"), directory.parseSymbolicLinkTargetInput("../media/./a"))
        assertNull(directory.parseSymbolicLinkTargetInput(""))
        assertNull(directory.parseSymbolicLinkTargetInput("  "))
        assertNull(directory.parseSymbolicLinkTargetInput("a\u0000b"))
    }

    // Причина, почему цель не прочитана: битая — нет цели, вне архива, петля; без доступа — не битая
    @Test
    fun targetProblem_brokenOrAccessDenied() {
        val missing = brokenLink("/d/a")
        val outside = brokenLink("/d/b", "/etc/hosts", SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE)
        val loop = brokenLink("/d/c", "c", SymbolicLinkTargetProblem.LOOP)
        val denied = accessDeniedLink("/d/e", "/data/x")
        val working = link("/d/f", "target.txt")

        listOf(missing, outside, loop).forEach {
            assertTrue(it.isBrokenSymbolicLink)
            assertFalse(it.isSymbolicLinkTargetAccessDenied)
            assertTrue(it.isSymbolicLinkTargetUnreadable)
            assertNull(it.symbolicLinkTargetPath)
        }
        assertFalse(denied.isBrokenSymbolicLink)
        assertTrue(denied.isSymbolicLinkTargetAccessDenied)
        assertTrue(denied.isSymbolicLinkTargetUnreadable)
        assertEquals(linuxPath("/data/x"), denied.symbolicLinkTargetPath)
        assertNull(working.symbolicLinkTargetProblem)
        assertFalse(working.isSymbolicLinkTargetUnreadable)
        assertNull(file("/d/g").symbolicLinkTargetProblem)
    }

    @Test
    fun targetError_toProblem() {
        assertEquals(
            SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE,
            ArchiveSymbolicLinkOutsideException("/a", "/etc").toSymbolicLinkTargetProblem(),
        )
        assertEquals(SymbolicLinkTargetProblem.LOOP, FileSystemLoopException("/a").toSymbolicLinkTargetProblem())
        assertEquals(SymbolicLinkTargetProblem.ACCESS_DENIED, AccessDeniedException("/a").toSymbolicLinkTargetProblem())
        assertEquals(SymbolicLinkTargetProblem.NOT_FOUND, NoSuchFileException("/a").toSymbolicLinkTargetProblem())
        assertEquals(SymbolicLinkTargetProblem.NOT_FOUND, IOException("boom").toSymbolicLinkTargetProblem())
    }

    // Вне архива цель показывается строкой как записана: путь внутри архива ввёл бы в заблуждение
    @Test
    fun displayPath_outsideArchive_asWritten() {
        val outside = brokenLink("/d/b", "../../x", SymbolicLinkTargetProblem.OUTSIDE_ARCHIVE)

        assertEquals("../../x", outside.symbolicLinkTargetDisplayPath("../../x"))
    }

    // В архиве — путь архива и путь внутри, как в крошках, а не URI archive://
    @Test
    fun displayPath_insideArchive_archiveFileAndEntry() {
        val link = fileItem(archivePath("/d/a.tar", "dir/link_up"))

        // Путь архива — как toUserFriendlyString (File.path: в JVM на Windows — с обратными слэшами)
        val archive = linuxPath("/d/a.tar").toUserFriendlyString()
        assertEquals("$archive/target.txt", link.symbolicLinkTargetDisplayPath("../target.txt"))
    }

    @Test
    fun absoluteTarget_keptAsIs() {
        val target = linuxPath("/data/test/link").resolveSymbolicLinkTarget("/storage/emulated/0/x.png")

        assertEquals(linuxPath("/storage/emulated/0/x.png"), target)
    }
}