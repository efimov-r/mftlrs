/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java8.nio.channels.SeekableByteChannel
import java8.nio.file.AccessDeniedException
import java8.nio.file.AccessMode
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.DirectoryStream
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.OpenOption
import java8.nio.file.Path
import java8.nio.file.PathMatcher
import java8.nio.file.WatchService
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileAttribute
import java8.nio.file.attribute.FileAttributeView
import java8.nio.file.attribute.FileTime
import java8.nio.file.attribute.UserPrincipalLookupService
import java8.nio.file.spi.FileSystemProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.lang.reflect.Proxy
import java.net.ConnectException
import java.net.URI

// Обход папок в поиске: что пропускается, а что его обрывает. Дерево — в памяти, ошибки чтения — по папкам
class WalkFileTreeSearchableTest {
    private val fileSystem = TreeFileSystem(
        "/s", "/s/a", "/s/a/x1", "/s/b", "/s/b/deep", "/s/b/deep/x2", "/s/c", "/s/c/x3", "/s/x0",
    )
    private val found = mutableListOf<String>()

    private val noConnection = IOException("нет связи", ConnectException("refused"))

    // intervalMillis = 0 — находки отдаются сразу, а не порциями по времени
    private fun search(intervalMillis: Long = 0) {
        WalkFileTreeSearchable.search(fileSystem.getPath("/s"), "x", intervalMillis) { paths ->
            found += paths.map { it.toString() }
        }
    }

    private fun assertSearchFails(expected: IOException) {
        assertSame(expected, assertThrows(IOException::class.java) { search() })
    }

    @Test
    fun wholeTree_firstLevelFirst() {
        search()

        assertEquals(listOf("/s/x0", "/s/a/x1", "/s/b/deep/x2", "/s/c/x3"), found)
    }

    @Test
    fun directoriesWithoutAccess_skipped() {
        fileSystem.listErrors["/s/a"] = AccessDeniedException("/s/a")
        fileSystem.listErrors["/s/b/deep"] = AccessDeniedException("/s/b/deep")
        search()

        assertEquals(listOf("/s/x0", "/s/c/x3"), found)
    }

    @Test
    fun searchDirectoryUnreadable_fails() {
        val accessDenied = AccessDeniedException("/s")
        fileSystem.listErrors["/s"] = accessDenied

        assertSearchFails(accessDenied)
    }

    @Test
    fun searchDirectoryMissing_fails() {
        val notFound = NoSuchFileException("/s")
        fileSystem.attributeErrors["/s"] = notFound

        assertSearchFails(notFound)
    }

    @Test
    fun searchDirectoryBrokenMidway_fails() {
        val error = IOException("EIO")
        fileSystem.iteratorErrors["/s"] = error

        assertSearchFails(error)
    }

    // Молчащий сервер ждали бы до таймаута на каждом запросе: после первого — больше ни одного
    @Test
    fun noConnectionAtStart_failsAfterOneRequest() {
        fileSystem.attributeErrors["/s"] = noConnection

        assertSearchFails(noConnection)
        assertEquals(listOf("/s"), fileSystem.failedRequests)
    }

    @Test
    fun connectionLostInFirstLevelDirectory_failsKeepingFound() {
        fileSystem.listErrors["/s/b"] = noConnection

        assertSearchFails(noConnection)
        assertEquals(listOf("/s/x0", "/s/a/x1"), found)
        assertEquals(listOf("/s/b"), fileSystem.failedRequests)
    }

    @Test
    fun connectionLostDeeper_fails() {
        fileSystem.listErrors["/s/b/deep"] = noConnection

        assertSearchFails(noConnection)
        assertEquals(listOf("/s/x0", "/s/a/x1"), found)
        assertEquals(listOf("/s/b/deep"), fileSystem.failedRequests)
    }

    @Test
    fun connectionLostInsideListing_fails() {
        fileSystem.iteratorErrors["/s/b"] = noConnection

        assertSearchFails(noConnection)
    }

    // Находки, которые ещё не отданы, после обрыва не читаются: ждали бы тот же сервер
    @Test
    fun connectionLost_pendingFoundNotReported() {
        fileSystem.listErrors["/s/b"] = noConnection
        assertThrows(IOException::class.java) { search(intervalMillis = 60_000) }

        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun interruption_isInterruptedIOException() {
        fileSystem.listErrors["/s/b"] = IOException(InterruptedException())

        assertThrows(InterruptedIOException::class.java) { search() }
    }
}

// Дерево папок в памяти: папка — путь, у которого есть вложенные. Всё, чего поиск не вызывает, — AssertionError
private class TreeFileSystem(vararg paths: String) : FileSystem() {
    private val paths = paths.map { TreePath(this, it) }
    private val provider = TreeProvider(this.paths)

    val attributeErrors: MutableMap<String, IOException> = provider.attributeErrors
    val listErrors: MutableMap<String, IOException> = provider.listErrors
    val iteratorErrors: MutableMap<String, IOException> = provider.iteratorErrors // после всех файлов папки
    val failedRequests: List<String> = provider.failedRequests

    override fun getPath(first: String, vararg more: String): Path = TreePath(this, first)

    override fun provider(): FileSystemProvider = provider

    override fun getSeparator(): String = "/"

    override fun isOpen(): Boolean = true

    override fun isReadOnly(): Boolean = true

    override fun close() = throw AssertionError()

    override fun newWatchService(): WatchService = throw AssertionError()

    override fun supportedFileAttributeViews(): MutableSet<String> = throw AssertionError()

    override fun getFileStores(): MutableIterable<FileStore> = throw AssertionError()

    override fun getUserPrincipalLookupService(): UserPrincipalLookupService = throw AssertionError()

    override fun getPathMatcher(syntaxAndPattern: String): PathMatcher = throw AssertionError()

    override fun getRootDirectories(): MutableIterable<Path> = throw AssertionError()
}

private val stubPath = Proxy.newProxyInstance(Path::class.java.classLoader, arrayOf(Path::class.java)) { _, method, _ ->
    throw AssertionError(method.name)
} as Path

private class TreePath(private val fileSystem: TreeFileSystem, val path: String) : Path by stubPath {
    override fun getFileSystem(): FileSystem = fileSystem

    override fun getFileName(): Path = TreePath(fileSystem, path.substringAfterLast('/'))

    override fun equals(other: Any?): Boolean = other is TreePath && other.path == path

    override fun hashCode(): Int = path.hashCode()

    override fun toString(): String = path
}

private class TreeProvider(private val paths: List<TreePath>) : FileSystemProvider() {
    val attributeErrors = mutableMapOf<String, IOException>()
    val listErrors = mutableMapOf<String, IOException>()
    val iteratorErrors = mutableMapOf<String, IOException>()
    val failedRequests = mutableListOf<String>()

    private fun failIfNeeded(path: Path, errors: Map<String, IOException>) {
        val error = errors[path.toString()] ?: return
        failedRequests += path.toString()
        throw error
    }

    private fun children(path: Path): List<Path> = paths.filter { it.path.substringBeforeLast('/') == path.toString() }

    @Suppress("UNCHECKED_CAST")
    override fun <A : BasicFileAttributes> readAttributes(
        path: Path,
        type: Class<A>,
        vararg options: LinkOption,
    ): A {
        failIfNeeded(path, attributeErrors)
        return TreeAttributes(isDirectory = children(path).isNotEmpty()) as A
    }

    override fun newDirectoryStream(dir: Path, filter: DirectoryStream.Filter<in Path>): DirectoryStream<Path> {
        failIfNeeded(dir, listErrors)
        return object : DirectoryStream<Path> {
            override fun iterator(): MutableIterator<Path> =
                iterator {
                    yieldAll(children(dir))
                    iteratorErrors[dir.toString()]?.let { throw DirectoryIteratorException(it) }
                }.asMutable()

            override fun close() {}
        }
    }

    private fun <T> Iterator<T>.asMutable(): MutableIterator<T> =
        object : MutableIterator<T>, Iterator<T> by this {
            override fun remove() = throw AssertionError()
        }

    override fun isSameFile(path: Path, path2: Path): Boolean = path == path2

    override fun getScheme(): String = "tree"

    override fun checkAccess(path: Path, vararg modes: AccessMode) = throw AssertionError()

    override fun copy(source: Path, target: Path, vararg options: CopyOption) = throw AssertionError()

    override fun move(source: Path, target: Path, vararg options: CopyOption) = throw AssertionError()

    override fun delete(path: Path) = throw AssertionError()

    override fun createDirectory(dir: Path, vararg attrs: FileAttribute<*>) = throw AssertionError()

    override fun <V : FileAttributeView> getFileAttributeView(
        path: Path,
        type: Class<V>,
        vararg options: LinkOption,
    ): V = throw AssertionError()

    override fun newFileSystem(uri: URI, env: MutableMap<String, *>): FileSystem = throw AssertionError()

    override fun getFileSystem(uri: URI): FileSystem = throw AssertionError()

    override fun getPath(uri: URI): Path = throw AssertionError()

    override fun getFileStore(path: Path): FileStore = throw AssertionError()

    override fun isHidden(path: Path): Boolean = throw AssertionError()

    override fun newByteChannel(
        path: Path,
        options: MutableSet<out OpenOption>,
        vararg attrs: FileAttribute<*>,
    ): SeekableByteChannel = throw AssertionError()

    override fun readAttributes(
        path: Path,
        attributes: String,
        vararg options: LinkOption,
    ): MutableMap<String, Any> = throw AssertionError()

    override fun setAttribute(path: Path, attribute: String, value: Any, vararg options: LinkOption) =
        throw AssertionError()
}

private class TreeAttributes(private val isDirectory: Boolean) : BasicFileAttributes {
    override fun lastModifiedTime(): FileTime = FileTime.fromMillis(0)

    override fun lastAccessTime(): FileTime = FileTime.fromMillis(0)

    override fun creationTime(): FileTime = FileTime.fromMillis(0)

    override fun isRegularFile(): Boolean = !isDirectory

    override fun isDirectory(): Boolean = isDirectory

    override fun isSymbolicLink(): Boolean = false

    override fun isOther(): Boolean = false

    override fun size(): Long = 0

    override fun fileKey(): Any? = null
}
