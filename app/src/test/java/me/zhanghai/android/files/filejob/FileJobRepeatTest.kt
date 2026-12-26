/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java8.nio.file.Path
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.filelist.linuxPath
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixUser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileJobRepeatTest {
    private val a: Path get() = linuxPath("/s/a.txt") // каждый раз новый: сравнение по значению
    private val b: Path get() = linuxPath("/s/b.txt")
    private val target: Path get() = linuxPath("/s/target")

    @Test
    fun copyAndMove_sameSourcesAndTarget() {
        assertRepeat(CopyFileJob(listOf(a, b), target), CopyFileJob(listOf(a, b), target))
        assertRepeat(MoveFileJob(listOf(a, b), target), MoveFileJob(listOf(a, b), target))

        assertNoRepeat(CopyFileJob(listOf(a, b), target), CopyFileJob(listOf(a), target))
        assertNoRepeat(CopyFileJob(listOf(a), target), CopyFileJob(listOf(a), linuxPath("/s/other")))
    }

    @Test
    fun differentOperations_noRepeat() {
        assertNoRepeat(CopyFileJob(listOf(a), target), MoveFileJob(listOf(a), target))
        assertNoRepeat(OpenFileJob(a, TEXT, withChooser = false), InstallApkJob(a))
    }

    @Test
    fun delete_samePaths() {
        assertRepeat(DeleteFileJob(listOf(a, b)), DeleteFileJob(listOf(a, b)))
        assertNoRepeat(DeleteFileJob(listOf(a, b)), DeleteFileJob(listOf(b)))
    }

    @Test
    fun archive_sameSourcesAndName() {
        val archive = linuxPath("/s/a.zip")

        assertRepeat(archiveJob(listOf(a), archive), archiveJob(listOf(a), linuxPath("/s/a.zip")))
        assertNoRepeat(archiveJob(listOf(a), archive), archiveJob(listOf(a), linuxPath("/s/b.zip")))
        assertNoRepeat(archiveJob(listOf(a), archive), archiveJob(listOf(b), archive)) // ответит ошибкой «Уже существует»
    }

    @Test
    fun openFromArchive_sameFileAndWay() {
        val job = OpenFileJob(archivePath("/s/a.zip", "a.txt"), TEXT, withChooser = false)

        assertRepeat(job, OpenFileJob(archivePath("/s/a.zip", "a.txt"), TEXT, withChooser = false))
        assertNoRepeat(job, OpenFileJob(archivePath("/s/a.zip", "b.txt"), TEXT, withChooser = false))
        assertNoRepeat(job, OpenFileJob(archivePath("/s/a.zip", "a.txt"), TEXT, withChooser = true))
        assertRepeat(InstallApkJob(archivePath("/s/a.zip", "a.apk")), InstallApkJob(archivePath("/s/a.zip", "a.apk")))
    }

    @Test
    fun permissions_sameValueAndRecursive() {
        val mode = setOf(PosixFileModeBit.OWNER_READ, PosixFileModeBit.OWNER_WRITE)

        assertRepeat(SetFileModeJob(a, mode, true, false), SetFileModeJob(a, mode.toSet(), true, false))
        assertNoRepeat(SetFileModeJob(a, mode, true, false), SetFileModeJob(a, mode, false, false))
        assertNoRepeat(
            SetFileModeJob(a, mode, true, false), SetFileModeJob(a, setOf(PosixFileModeBit.OWNER_READ), true, false),
        )
        assertRepeat(SetFileOwnerJob(a, PosixUser(1, null), true), SetFileOwnerJob(a, PosixUser(1, null), true))
        assertNoRepeat(SetFileOwnerJob(a, PosixUser(1, null), true), SetFileOwnerJob(a, PosixUser(2, null), true))
        assertRepeat(SetFileGroupJob(a, PosixGroup(1, null), true), SetFileGroupJob(a, PosixGroup(1, null), true))
        assertRepeat(SetFileSeLinuxContextJob(a, "u:r:s", true), SetFileSeLinuxContextJob(a, "u:r:s", true))
        assertNoRepeat(SetFileSeLinuxContextJob(a, "u:r:s", true), SetFileSeLinuxContextJob(a, "u:r:t", true))
        assertRepeat(RestoreFileSeLinuxContextJob(a, true), RestoreFileSeLinuxContextJob(a, true))
    }

    @Test
    fun createRenameSave_sameParameters() {
        assertRepeat(CreateFileJob(a, false), CreateFileJob(a, false))
        assertNoRepeat(CreateFileJob(a, false), CreateFileJob(a, true))
        assertRepeat(RenameFileJob(a, "c"), RenameFileJob(a, "c"))
        assertNoRepeat(RenameFileJob(a, "c"), RenameFileJob(a, "d"))
        assertRepeat(SaveFileJob(a, b), SaveFileJob(a, b))
        assertNoRepeat(SaveFileJob(a, b), SaveFileJob(a, target))
    }

    // Редактор ждёт ответа каждой записи
    @Test
    fun write_neverRepeat() {
        val content = byteArrayOf(1)

        assertNoRepeat(WriteFileJob(a, content, null), WriteFileJob(a, content, null))
    }

    @Test
    fun canceled_noRepeat() {
        val job = DeleteFileJob(listOf(a)).apply { isCanceled = true }

        assertNoRepeat(job, DeleteFileJob(listOf(a)))
    }

    private fun archiveJob(sources: List<Path>, archive: Path) = ArchiveFileJob(sources, archive, 0, 0, null)

    private fun assertRepeat(running: FileJob, job: FileJob) = assertTrue(running.isRepeatedBy(job))

    private fun assertNoRepeat(running: FileJob, job: FileJob) = assertFalse(running.isRepeatedBy(job))

    private companion object {
        val TEXT = MimeType.TEXT_PLAIN
    }
}
