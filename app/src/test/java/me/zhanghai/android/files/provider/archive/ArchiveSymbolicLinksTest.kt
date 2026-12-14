/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.archive

import java8.nio.file.FileSystemLoopException
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import java8.nio.file.Path
import me.zhanghai.android.files.filelist.archivePath
import me.zhanghai.android.files.provider.archive.archiver.ReadArchive
import me.zhanghai.android.files.provider.common.PosixFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveSymbolicLinksTest {
    private val archive = "/data/test/links.tar"

    // Записи тестового архива: папки, файлы, ссылки
    private val entries: Map<Path, ReadArchive.Entry> = listOf(
        directory(""),
        directory("dir"),
        directory("dir/sub"),
        file("dir/sub/deep.txt"),
        file("target.txt"),
        link("link_to_file", "target.txt"),
        link("link_to_dir", "dir/sub"),
        link("dir/link_up", "../target.txt"),
        link("link_chain", "link_to_file"),
        link("link_missing", "missing"),
        link("link_absolute", "/etc/hosts"),
        link("link_escape", "../outside.txt"),
        link("dir/link_escape_deep", "../../x"),
        link("link_loop_a", "link_loop_b"),
        link("link_loop_b", "link_loop_a"),
        link("link_self", "link_self"),
        link("link_dot", "./dir/./sub/../sub"),
        link("link_through_file", "target.txt/x"),
        link("link_empty", ""),
    ).associateBy { archivePath(archive, it.name) }

    private fun resolve(entry: String, followLinks: Boolean = true): Path =
        resolveArchiveEntryPath(archivePath(archive, entry), followLinks) { entries[it] }

    private fun path(entry: String): Path = archivePath(archive, entry)

    @Test
    fun plainPaths_unchanged() {
        assertEquals(path(""), resolve(""))
        assertEquals(path("dir/sub/deep.txt"), resolve("dir/sub/deep.txt"))
    }

    @Test
    fun followLinks_resolvesToTarget() {
        assertEquals(path("target.txt"), resolve("link_to_file"))
        assertEquals(path("dir/sub"), resolve("link_to_dir"))
        assertEquals(path("target.txt"), resolve("dir/link_up"))
        assertEquals(path("target.txt"), resolve("link_chain"))
        assertEquals(path("dir/sub"), resolve("link_dot"))
    }

    @Test
    fun noFollowLinks_keepsLastLink() {
        assertEquals(path("link_to_file"), resolve("link_to_file", false))
        assertEquals(path("link_missing"), resolve("link_missing", false))
        assertEquals(path("link_loop_a"), resolve("link_loop_a", false))
    }

    // Ссылка в середине пути разрешается всегда — и без перехода по последней части
    @Test
    fun linkInsidePath_alwaysResolved() {
        assertEquals(path("dir/sub/deep.txt"), resolve("link_to_dir/deep.txt"))
        assertEquals(path("dir/sub/deep.txt"), resolve("link_to_dir/deep.txt", false))
        assertEquals(path("dir"), resolve("link_to_dir/.."))
    }

    @Test
    fun missingTarget_noSuchFile() {
        assertThrows(NoSuchFileException::class.java) { resolve("link_missing") }
        assertThrows(NoSuchFileException::class.java) { resolve("link_empty") }
        assertThrows(NoSuchFileException::class.java) { resolve("nothing") }
    }

    @Test
    fun targetOutsideArchive_outsideException() {
        val absolute = assertThrows(ArchiveSymbolicLinkOutsideException::class.java) { resolve("link_absolute") }
        assertEquals("/etc/hosts", absolute.target)
        assertThrows(ArchiveSymbolicLinkOutsideException::class.java) { resolve("link_escape") }
        assertThrows(ArchiveSymbolicLinkOutsideException::class.java) { resolve("dir/link_escape_deep") }
        // Для остального кода — просто нет файла
        assertTrue(NoSuchFileException::class.java.isAssignableFrom(ArchiveSymbolicLinkOutsideException::class.java))
    }

    @Test
    fun loop_loopException() {
        assertThrows(FileSystemLoopException::class.java) { resolve("link_loop_a") }
        assertThrows(FileSystemLoopException::class.java) { resolve("link_self") }
    }

    @Test
    fun fileInsidePath_notDirectory() {
        assertThrows(NotDirectoryException::class.java) { resolve("link_through_file") }
        assertThrows(NotDirectoryException::class.java) { resolve("target.txt/x") }
    }

    private fun directory(name: String) = entry(name, PosixFileType.DIRECTORY, null)

    private fun file(name: String) = entry(name, PosixFileType.REGULAR_FILE, null)

    private fun link(name: String, target: String) = entry(name, PosixFileType.SYMBOLIC_LINK, target)

    private fun entry(name: String, type: PosixFileType, target: String?) =
        ReadArchive.Entry(name, false, null, null, null, type, 0, null, null, emptySet(), target)
}
